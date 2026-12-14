package com.fams.module.liuxun;

import com.fams.common.ApiException;
import com.fams.common.ErrorCode;
import com.fams.engine.GenericService;
import com.fams.module.approval.ApprovalSupport;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 柳讯「我方发起草稿」方向的流程完成结算。
 *
 * <p>出站草稿由我方建单并提交，柳讯只负责审批；审批完成回调时，
 * 本地已存在对应单据与资产卡，本服务只把该单据推进到 DONE、结算已有资产
 * （入库 PENDING_INBOUND→IDLE）、写审批轨迹与回写审批链接，绝不新建资产卡。</p>
 *
 * <p>关联键（按优先级）：回调 {@code flowSerialNumber}（即出站时回写的 instanceCode）
 * → 本地 {@code externalFlowNo}；其次 {@code localDocCode} → 本地单据 code；
 * 再次明细 {@code items[].assetCode} → 本地单据 assetId。命中即视为出站来源。</p>
 *
 * <p>幂等按 {@code flowSerialNumber}：结果写进 operation-logs（结构化前缀），
 * 重复推送返回首次结果，不重复推进状态。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LiuxunCallbackSettlementService {

    private static final String ASSETS = "fixed-assets";
    private static final String APPROVALS = "fixed-asset-doc-approvals";
    private static final String LOGS = "operation-logs";
    private static final String MODULE = "柳讯审批";
    private static final String ACTION = "出站草稿结算";
    private static final String RESULT_PREFIX = "LIUXUN_SETTLE::";

    private final GenericService genericService;

    /** 结算结果（与直落服务同形，便于回调控制器统一 ack）。 */
    public static class SettlementResult {
        private final String docCode;
        private final List<Map<String, Object>> items;

        public SettlementResult(String docCode, List<Map<String, Object>> items) {
            this.docCode = docCode;
            this.items = items;
        }

        public String getDocCode() { return docCode; }
        public List<Map<String, Object>> getItems() { return items; }
    }

    /**
     * 尝试按出站来源结算。命中本地 LIUXUN 单据则结算并返回结果；
     * 未命中返回 {@code null}，由调用方决定是否落入早期入站直落（留档路径）。
     */
    @Transactional
    public SettlementResult settleIfOutbound(String flowSerialNumber, Map<String, Object> payload,
                                             List<Map<String, Object>> lines, String docType) {
        // 幂等：已有结算结果直接返回
        SettlementResult existing = findResult(flowSerialNumber);
        if (existing != null) {
            log.info("[liuxun-settle] 幂等命中，返回首次结果: {}", flowSerialNumber);
            return existing;
        }

        Map<String, Object> hit = findOutboundDoc(flowSerialNumber, payload, lines, docType);
        if (hit == null) {
            return null;
        }

        String collection = text(hit.get("__collection"));
        String docId = text(hit.get("id"));
        String docCode = firstNotBlank(text(hit.get("code")), text(hit.get("docNo")));
        String bizType = text(hit.get("bizType"));
        if (bizType.isEmpty()) {
            bizType = ApprovalSupport.bizTypeOf(ApprovalSupport.docKeyOf(collection));
        }
        String redirect = firstNotBlank(text(payload.get("redirect")), text(payload.get("externalApprovalUrl")));
        String statusCode = text(payload.get("status"));

        // 1) 推进本地单据到 DONE，写柳讯审批回执字段（逐字段 patch，绕开通用 CRUD 状态守卫）
        genericService.patchField(collection, docId, "status", "DONE", null);
        genericService.patchField(collection, docId, "finishTime", LocalDateTime.now(), null);
        genericService.patchField(collection, docId, "externalStatus",
                statusCode.isEmpty() ? "FLOW_COMPLETED" : statusCode, null);
        if (!redirect.isEmpty()) {
            genericService.patchField(collection, docId, "externalApprovalUrl", redirect, null);
        }
        // DRAFT_READY 是草稿就绪占用标记，审批完结后清空
        if ("DRAFT_READY".equals(text(hit.get("holdReason")))) {
            genericService.patchField(collection, docId, "holdReason", "", null);
        }

        // 2) 结算已有资产，不建卡
        String assetId = text(hit.get("assetId"));
        List<Map<String, Object>> resultItems = new ArrayList<>();
        if (!assetId.isEmpty()) {
            settleExistingAsset(bizType, assetId, hit);
            String assetCode = firstNotBlank(text(hit.get("assetCode")), text(genericService.get(ASSETS, assetId).get("code")));
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("assetName", text(hit.get("assetName")));
            item.put("assetCode", assetCode);
            resultItems.add(item);
        }

        // 3) 审批轨迹（结算留痕，走独立写入，不回滚审批结论）
        writeApproval(docKeyOf(collection), docId, docCode, bizType, flowSerialNumber, resultItems.size(), redirect);

        SettlementResult result = new SettlementResult(docCode, resultItems);
        saveResult(flowSerialNumber, docCode, resultItems);
        log.info("[liuxun-settle] 结算完成: {} doc={} biz={} 资产 {} 项",
                flowSerialNumber, docCode, bizType, resultItems.size());
        return result;
    }

    /**
     * 多键定位本地出站单据：externalFlowNo（instanceCode）→ localDocCode（单据 code）
     * → items[].assetCode（单据 assetId）。只在 approvalSource=LIUXUN 的单据里匹配，
     * 避免误命中内部审批单据。
     */
    private Map<String, Object> findOutboundDoc(String flowSerialNumber, Map<String, Object> payload,
                                                List<Map<String, Object>> lines, String docType) {
        String localDocCode = firstNotBlank(text(payload.get("localDocCode")), text(payload.get("docCode")));
        List<String> assetCodes = new ArrayList<>();
        if (lines != null) {
            for (Map<String, Object> line : lines) {
                String code = firstNotBlank(text(line.get("assetCode")), text(line.get("sourceAssetCode")));
                if (!code.isEmpty()) assetCodes.add(code);
            }
        }

        // 候选集合：docType 对应的集合优先；未知时遍历所有审批单据集合
        List<String> collections = new ArrayList<>();
        String byDocType = collectionOfDocType(docType);
        if (byDocType != null) {
            collections.add(byDocType);
        } else {
            collections.addAll(ApprovalSupport.approvalCollections());
        }

        for (String collection : collections) {
            // 键1：externalFlowNo = 回调 flowSerialNumber（instanceCode）
            if (!flowSerialNumber.isEmpty()) {
                Map<String, Object> hit = findBy(collection, "externalFlowNo", flowSerialNumber);
                if (hit != null) return withCollection(hit, collection);
            }
            // 键2：本地单号
            if (!localDocCode.isEmpty()) {
                Map<String, Object> hit = findBy(collection, "code", localDocCode);
                if (hit != null && "LIUXUN".equals(text(hit.get("approvalSource")))) {
                    return withCollection(hit, collection);
                }
            }
            // 键3：明细资产编码 → 本地单据 assetId
            for (String assetCode : assetCodes) {
                Map<String, Object> asset = findBy(ASSETS, "code", assetCode);
                String assetId = asset == null ? "" : text(asset.get("id"));
                if (assetId.isEmpty()) continue;
                Map<String, Object> hit = findBy(collection, "assetId", assetId);
                if (hit != null && "LIUXUN".equals(text(hit.get("approvalSource")))) {
                    return withCollection(hit, collection);
                }
            }
        }
        return null;
    }

    /** 键1 的 externalFlowNo 命中还要确认来源是柳讯，避免误命中内部单据 */
    private Map<String, Object> findBy(String collection, String field, String value) {
        Map<String, String[]> q = new HashMap<>();
        q.put(field, new String[]{value});
        List<Map<String, Object>> rows = genericService.listInternal(collection, q);
        if (rows == null || rows.isEmpty()) return null;
        for (Map<String, Object> row : rows) {
            if ("externalFlowNo".equals(field)) {
                // externalFlowNo 是柳讯单据专有，能命中基本可判定来源；再校验一次更稳妥
                if ("LIUXUN".equals(text(row.get("approvalSource")))) return row;
            } else {
                return row;
            }
        }
        return null;
    }

    private Map<String, Object> withCollection(Map<String, Object> row, String collection) {
        Map<String, Object> copy = new LinkedHashMap<>(row);
        copy.put("__collection", collection);
        return copy;
    }

    /** 结算已有资产（不建卡）：入库 PENDING_INBOUND→IDLE 并补入库日期；其余类型仅留痕。 */
    private void settleExistingAsset(String bizType, String assetId, Map<String, Object> doc) {
        Map<String, Object> asset = genericService.get(ASSETS, assetId);
        String current = asset == null ? "" : text(asset.get("status"));
        if ("INBOUND".equals(bizType)) {
            if ("PENDING_INBOUND".equals(current)) {
                genericService.patchField(ASSETS, assetId, "status", "IDLE", null);
                genericService.patchField(ASSETS, assetId, "inboundDate", LocalDate.now().toString(), null);
                log.info("[liuxun-settle] 入库结算，账外资产转空闲 assetId={}", assetId);
            } else {
                log.info("[liuxun-settle] 入库资产已结算或状态非待入库，跳过 status={} assetId={}", current, assetId);
            }
        } else {
            log.info("[liuxun-settle] biz={} 出站结算暂只留痕，资产状态未改 assetId={}", bizType, assetId);
        }
    }

    private void writeApproval(String docKey, String docId, String docCode, String bizType,
                               String flowSerialNumber, int itemCount, String redirect) {
        try {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("docKey", docKey == null ? "inbound" : docKey);
            row.put("docId", docId);
            row.put("docCode", docCode.isEmpty() ? flowSerialNumber : docCode);
            row.put("bizType", bizType);
            row.put("stepKey", "liuxun-flow-complete");
            row.put("stepName", "柳讯审批完成");
            row.put("result", "AGREE");
            row.put("comment", "柳讯审批完成（我方发起草稿），结算 " + itemCount + " 项"
                    + (redirect.isEmpty() ? "" : "，审批单：" + redirect));
            row.put("approverName", "柳讯审批");
            row.put("time", LocalDateTime.now());
            genericService.createIndependent(APPROVALS, row);
        } catch (RuntimeException e) {
            log.warn("[liuxun-settle] 审批轨迹写入失败: {}", e.getMessage());
        }
    }

    private SettlementResult findResult(String flowSerialNumber) {
        Map<String, String[]> q = new HashMap<>();
        q.put("module", new String[]{MODULE});
        q.put("action", new String[]{ACTION});
        q.put("target", new String[]{flowSerialNumber});
        List<Map<String, Object>> rows = genericService.listInternal(LOGS, q);
        for (Map<String, Object> row : rows) {
            String detail = text(row.get("detail"));
            int at = detail.indexOf(RESULT_PREFIX);
            if (at < 0) continue;
            String json = detail.substring(at + RESULT_PREFIX.length());
            try {
                Map<String, Object> parsed = new com.fasterxml.jackson.databind.ObjectMapper().readValue(json, Map.class);
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> items = (List<Map<String, Object>>) parsed.get("items");
                return new SettlementResult(text(parsed.get("docCode")),
                        items == null ? Collections.emptyList() : items);
            } catch (Exception e) {
                log.warn("[liuxun-settle] 幂等结果解析失败: {}", flowSerialNumber);
            }
        }
        return null;
    }

    private void saveResult(String flowSerialNumber, String docCode, List<Map<String, Object>> items) {
        try {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("docCode", docCode);
            result.put("items", items);
            Map<String, Object> row = new HashMap<>();
            row.put("module", MODULE);
            row.put("action", ACTION);
            row.put("target", flowSerialNumber);
            row.put("result", "SUCCESS");
            row.put("operator", "liuxun");
            row.put("detail", RESULT_PREFIX + new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(result));
            genericService.createIndependent(LOGS, row);
        } catch (Exception e) {
            log.warn("[liuxun-settle] 幂等结果保存失败: {}", e.getMessage());
        }
    }

    private static String collectionOfDocType(String docType) {
        if (docType == null || docType.trim().isEmpty()) return null;
        for (String collection : ApprovalSupport.approvalCollections()) {
            String docKey = ApprovalSupport.docKeyOf(collection);
            if (docType.equalsIgnoreCase(ApprovalSupport.bizTypeOf(docKey))) return collection;
        }
        return null;
    }

    private static String docKeyOf(String collection) {
        return ApprovalSupport.docKeyOf(collection);
    }

    private static String firstNotBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.trim().isEmpty()) return v.trim();
        }
        return "";
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
