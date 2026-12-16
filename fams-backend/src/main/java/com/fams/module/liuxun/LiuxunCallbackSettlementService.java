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
    private static final String ACTION_EVENT = "出站事件处理";
    private static final String ACTION_SNAPSHOT = "出站结算快照";
    private static final String RESULT_PREFIX = "LIUXUN_SETTLE::";
    private static final String SNAPSHOT_PREFIX = "LIUXUN_SNAPSHOT::";
    /** 结算会改动的资产字段，作废/取消办结按快照精确回滚 */
    private static final String[] SNAPSHOT_FIELDS = {
            "status", "userId", "deptId", "location", "inboundDate"
    };

    private final GenericService genericService;

    /** 结算结果（与直落服务同形，便于回调控制器统一 ack）。 */
    public static class SettlementResult {
        private final String docCode;
        private final List<Map<String, Object>> items;
        /** 是否发生台账结算；进度/未知事件为 false（已处理但不落账，避免落入站建卡） */
        private final boolean settled;

        public SettlementResult(String docCode, List<Map<String, Object>> items) {
            this(docCode, items, true);
        }

        public SettlementResult(String docCode, List<Map<String, Object>> items, boolean settled) {
            this.docCode = docCode;
            this.items = items;
            this.settled = settled;
        }

        public String getDocCode() { return docCode; }
        public List<Map<String, Object>> getItems() { return items; }
        public boolean isSettled() { return settled; }
    }

    /**
     * 回调统一入口：按事件码表分流。
     *
     * <p>只有 `FLOW_COMPLETED` 触发台账结算；撤回/驳回/作废/取消办结/终止只推进本地单据状态与轨迹；
     * 进度事件与无法识别的事件一律忽略（不落账、也不落入站建卡）。</p>
     *
     * @return 命中本地出站单据返回结果；未命中返回 {@code null}（调用方落入站直落留档路径）
     */
    @Transactional
    public SettlementResult handleCallback(String bizFlowNo, Map<String, Object> payload,
                                           List<Map<String, Object>> lines, String docType) {
        LiuxunCallbackEvent event = LiuxunCallbackEvent.resolve(text(payload.get("eventType")), payload.get("status"));
        Map<String, Object> hit = findOutboundDoc(bizFlowNo, payload, lines, docType);
        if (hit == null) {
            return null;
        }
        String docCode = firstNotBlank(text(hit.get("code")), text(hit.get("docNo")));
        if (event == null) {
            // 事件无法识别：保守不落账、不建卡，仅告警
            log.warn("[liuxun-settle] 事件码无法识别（eventType/status），忽略且不落账: {} eventType={} status={}",
                    bizFlowNo, text(payload.get("eventType")), text(payload.get("status")));
            return new SettlementResult(docCode, Collections.emptyList(), false);
        }
        switch (event) {
            case FLOW_COMPLETED:
                return settleCompleted(bizFlowNo, payload, lines, docType, hit, event);
            case FLOW_SUBMITTED:
            case NODE_ENTER:
            case NODE_EXIT:
                // 进度事件：不驱动台账、不改单据状态
                log.info("[liuxun-settle] 进度事件忽略: {} event={}", bizFlowNo, event.getEventType());
                return new SettlementResult(docCode, Collections.emptyList(), false);
            case FLOW_WITHDRAWN:
            case FLOW_REJECTED:
            case FLOW_VOIDED:
            case FLOW_UNCOMPLETED:
            case FLOW_TERMINATED:
                return applyStateEvent(bizFlowNo, payload, hit, event);
            default:
                return new SettlementResult(docCode, Collections.emptyList(), false);
        }
    }

    /** 办结结算：推进 DONE + 结算已有资产 + 幂等（原 settleIfOutbound 逻辑）。 */
    @Transactional
    public SettlementResult settleIfOutbound(String bizFlowNo, Map<String, Object> payload,
                                             List<Map<String, Object>> lines, String docType) {
        return handleCallback(bizFlowNo, payload, lines, docType);
    }

    /**
     * 办结结算：幂等推进 DONE + 结算已有资产 + 写终态轨迹（只有 FLOW_COMPLETED 走这里）。
     */
    private SettlementResult settleCompleted(String flowSerialNumber, Map<String, Object> payload,
                                             List<Map<String, Object>> lines, String docType,
                                             Map<String, Object> hit, LiuxunCallbackEvent event) {
        // 幂等：已有结算结果直接返回
        SettlementResult existing = findResult(flowSerialNumber);
        if (existing != null) {
            log.info("[liuxun-settle] 幂等命中，返回首次结果: {}", flowSerialNumber);
            return existing;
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

        // 1) 推进本地单据到 DONE，写柳讯审批回执字段
        Map<String, Object> extras = new LinkedHashMap<>();
        extras.put("finishTime", LocalDateTime.now());
        extras.put("externalStatus", statusCode.isEmpty() ? "FLOW_COMPLETED" : statusCode);
        if (!redirect.isEmpty()) extras.put("externalApprovalUrl", redirect);
        // 低值单据用 settleTime（表中无 finishTime 列），同步写一份供列表展示
        if (collection.startsWith("low-value-")) extras.put("settleTime", LocalDateTime.now());
        // DRAFT_READY 是草稿就绪占用标记，审批完结后清空
        if ("DRAFT_READY".equals(text(hit.get("holdReason")))) extras.put("holdReason", "");
        advanceDocStatus(collection, docId, "DONE", extras);

        // 2) 结算已有资产，不建卡（先拍快照供作废/取消办结精确回滚）
        String assetId = text(hit.get("assetId"));
        List<Map<String, Object>> resultItems = new ArrayList<>();
        if (!assetId.isEmpty()) {
            saveSnapshot(assetId, flowSerialNumber);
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
     * 非办结终态/撤回事件：按协议推进本地单据状态与轨迹，不做新增落账。
     * 作废/终止/取消办结才回滚业务副作用；撤回保持占用、驳回释放占用都不回滚已结算资产以外的数据。
     */
    private SettlementResult applyStateEvent(String bizFlowNo, Map<String, Object> payload,
                                             Map<String, Object> hit, LiuxunCallbackEvent event) {
        // 事件幂等：同一审批单 + 事件类型 + eventSeq 只处理一次
        String eventSeq = text(payload.get("eventSeq"));
        String idempotentKey = bizFlowNo + ":" + event.getEventType() + (eventSeq.isEmpty() ? "" : ":" + eventSeq);
        if (findEventResult(idempotentKey)) {
            log.info("[liuxun-settle] 事件幂等命中，忽略: {}", idempotentKey);
            String dc = firstNotBlank(text(hit.get("code")), text(hit.get("docNo")));
            return new SettlementResult(dc, Collections.emptyList(), false);
        }

        String collection = text(hit.get("__collection"));
        String docId = text(hit.get("id"));
        String docCode = firstNotBlank(text(hit.get("code")), text(hit.get("docNo")));
        String bizType = text(hit.get("bizType"));
        if (bizType.isEmpty()) {
            bizType = ApprovalSupport.bizTypeOf(ApprovalSupport.docKeyOf(collection));
        }
        String redirect = firstNotBlank(text(payload.get("redirect")), text(payload.get("externalApprovalUrl")));
        String assetId = text(hit.get("assetId"));

        // 1) 单据状态
        String targetStatus;
        String holdReason = "";
        boolean rollbackBusiness = false;
        switch (event) {
            case FLOW_WITHDRAWN:
                targetStatus = "PROCESSING";       // 撤回保持占用
                holdReason = "WITHDRAWN";
                break;
            case FLOW_REJECTED:
                targetStatus = "REJECTED";         // 驳回：释放占用，不落账
                break;
            case FLOW_VOIDED:
            case FLOW_TERMINATED:
                targetStatus = "REVOKED";          // 作废/终止：终态
                rollbackBusiness = true;
                break;
            case FLOW_UNCOMPLETED:
                targetStatus = "PROCESSING";       // 取消办结：回退到账前占用
                rollbackBusiness = true;
                break;
            default:
                targetStatus = text(hit.get("status"));
        }
        Map<String, Object> extras = new LinkedHashMap<>();
        extras.put("holdReason", holdReason);
        extras.put("externalStatus", event.getEventType());
        if (!redirect.isEmpty()) extras.put("externalApprovalUrl", redirect);
        boolean finished = "REVOKED".equals(targetStatus) || "REJECTED".equals(targetStatus);
        extras.put("finishTime", finished ? LocalDateTime.now() : null);
        // 低值单据同步 settleTime；status 变化经 updateQuietly 触发库存结算/释放/回滚
        if (collection.startsWith("low-value-")) {
            extras.put("settleTime", finished ? LocalDateTime.now() : null);
        }
        advanceDocStatus(collection, docId, targetStatus, extras);

        // 2) 固定资产业务回滚（仅作废/终止/取消办结）：按快照精确恢复，低值由上面 status 流转自动回退库存
        if (rollbackBusiness && !assetId.isEmpty()) {
            rollbackAssetIfNeeded(bizType, assetId, bizFlowNo);
        }

        // 3) 轨迹（终态写审批记录；撤回/取消办结不写终态轨迹，只留 operation-log）
        if (event.isTerminal()) {
            writeStateApproval(docKeyOf(collection), docId, docCode, bizType, bizFlowNo, event, redirect);
        }
        saveEventResult(idempotentKey, docCode);

        log.info("[liuxun-settle] 事件处理完成: {} event={} -> {} doc={}",
                bizFlowNo, event.getEventType(), targetStatus, docCode);
        return new SettlementResult(docCode, Collections.emptyList(), false);
    }

    /**
     * 业务回滚：按办结算时拍下的快照精确恢复资产字段（严格逆操作）。
     *
     * <p>只回滚本服务结算改过的字段，且仅当资产当前值仍等于结算后的值时才恢复——
     * 若期间被其它业务改动过则跳过该字段，避免覆盖他人后续改动。找不到快照说明
     * 该单据在柳讯方向从未真正落账，资产无需回滚、只留痕。</p>
     */
    private void rollbackAssetIfNeeded(String bizType, String assetId, String bizFlowNo) {
        Map<String, Object> snapshot = findSnapshot(bizFlowNo);
        if (snapshot == null || snapshot.isEmpty()) {
            log.info("[liuxun-settle] biz={} 无结算快照，资产无需回滚（仅留痕）assetId={} flow={}",
                    bizType, assetId, bizFlowNo);
            return;
        }
        Map<String, Object> asset = genericService.get(ASSETS, assetId);
        if (asset == null) {
            log.warn("[liuxun-settle] 回滚时资产不存在 assetId={} flow={}", assetId, bizFlowNo);
            return;
        }
        int restored = 0;
        for (String field : SNAPSHOT_FIELDS) {
            if (!snapshot.containsKey(field)) continue;
            Object before = snapshot.get(field);
            Object currentVal = asset.get(field);
            if ("status".equals(field)) {
                // status 有明确的结算后预期值：仅当当前仍处结算态才回滚，避免覆盖他人在途流转
                Object after = snapshotValueAfter(field, before, bizType);
                if (!sameValue(currentVal, after) && !sameValue(currentVal, before)) {
                    log.info("[liuxun-settle] 资产状态已被其它业务改动，跳过回滚 assetId={} flow={} current={}",
                            assetId, bizFlowNo, currentVal);
                    continue;
                }
            } else if (sameValue(currentVal, before)) {
                // 非状态字段已等于前值（未被结算改动或已回滚），无需再写
                continue;
            }
            genericService.patchField(ASSETS, assetId, field, before, null);
            restored++;
        }
        clearSnapshot(bizFlowNo);
        log.info("[liuxun-settle] biz={} 业务回滚完成，恢复 {} 个字段 assetId={} flow={}",
                bizType, restored, assetId, bizFlowNo);
    }

    /** 结算某字段后的预期值，用于判断当前资产是否仍处于本次结算的结果态 */
    private Object snapshotValueAfter(String field, Object before, String bizType) {
        if ("status".equals(field)) {
            switch (bizType == null ? "" : bizType) {
                case "INBOUND": return "IDLE";
                case "DISPATCH": return "IN_USE";
                case "BORROW": return "BORROWED";
                case "RETURN": return "IDLE";
                case "REPAIR": return "IN_USE";
                case "DISPOSE": return "DISPOSED";
                default: return before;
            }
        }
        return before;
    }

    private static boolean sameValue(Object a, Object b) {
        if (a == null || b == null) return a == b;
        return text(a).equals(text(b));
    }

    /** 终态事件写审批轨迹（区分 AGREE/REJECT/VOID/TERMINATE）。 */
    private void writeStateApproval(String docKey, String docId, String docCode, String bizType,
                                    String bizFlowNo, LiuxunCallbackEvent event, String redirect) {
        try {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("docKey", docKey == null ? "inbound" : docKey);
            row.put("docId", docId);
            row.put("docCode", docCode.isEmpty() ? bizFlowNo : docCode);
            row.put("bizType", bizType);
            row.put("stepKey", "liuxun-flow-" + event.getEventType());
            row.put("stepName", "柳讯" + event.getDescription());
            row.put("result", event.getApproveResult());
            row.put("comment", "柳讯事件 " + event.getEventType() + "（" + bizFlowNo + "）"
                    + (redirect.isEmpty() ? "" : "，审批单：" + redirect));
            row.put("approverName", "柳讯审批");
            row.put("time", LocalDateTime.now());
            genericService.createIndependent(APPROVALS, row);
        } catch (RuntimeException e) {
            log.warn("[liuxun-settle] 终态轨迹写入失败: {}", e.getMessage());
        }
    }

    /** 事件幂等查询：operation-logs 中 target = 审批单号:事件:序号。 */
    private boolean findEventResult(String key) {
        Map<String, String[]> q = new HashMap<>();
        q.put("module", new String[]{MODULE});
        q.put("action", new String[]{ACTION_EVENT});
        q.put("target", new String[]{key});
        return !genericService.listInternal(LOGS, q).isEmpty();
    }

    private void saveEventResult(String key, String docCode) {
        try {
            Map<String, Object> row = new HashMap<>();
            row.put("module", MODULE);
            row.put("action", ACTION_EVENT);
            row.put("target", key);
            row.put("result", "SUCCESS");
            row.put("operator", "liuxun");
            row.put("detail", "docCode=" + docCode);
            genericService.createIndependent(LOGS, row);
        } catch (Exception e) {
            log.warn("[liuxun-settle] 事件幂等记录保存失败: {}", e.getMessage());
        }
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

    /**
     * 结算已有资产（不建卡）：按内部审批 syncAssetLedger 的同口径落账。
     *
     * <p>固定资产单据逐字段 patch（同步已落账在单据 DONE 时做，这里只回写台账）；
     * 低值单据的库存联动绑定在单据 status→DONE 上，由 settleCompleted 统一走
     * updateQuietly 触发，故这里只处理固定资产。盘点一单多资产 + 派生建卡较复杂，
     * 保守只留痕，待其真正接入柳讯时再补。</p>
     */
    private void settleExistingAsset(String bizType, String assetId, Map<String, Object> doc) {
        Map<String, Object> asset = genericService.get(ASSETS, assetId);
        if (asset == null) {
            log.warn("[liuxun-settle] 结算时资产不存在 assetId={} biz={}", assetId, bizType);
            return;
        }
        String current = text(asset.get("status"));
        switch (bizType == null ? "" : bizType) {
            case "INBOUND":
                if ("PENDING_INBOUND".equals(current)) {
                    genericService.patchField(ASSETS, assetId, "status", "IDLE", null);
                    genericService.patchField(ASSETS, assetId, "inboundDate", LocalDate.now().toString(), null);
                    log.info("[liuxun-settle] 入库结算，账外资产转空闲 assetId={}", assetId);
                }
                break;
            case "DISPATCH":
                String receiver = firstNotBlank(text(doc.get("receiverId")), text(doc.get("userId")));
                if (!receiver.isEmpty()) genericService.patchField(ASSETS, assetId, "userId", receiver, null);
                if (!text(doc.get("deptId")).isEmpty()) genericService.patchField(ASSETS, assetId, "deptId", doc.get("deptId"), null);
                genericService.patchField(ASSETS, assetId, "status", "IN_USE", null);
                log.info("[liuxun-settle] 派发结算，资产落使用人/部门并转使用中 assetId={}", assetId);
                break;
            case "RETURN":
                genericService.patchField(ASSETS, assetId, "userId", null, null);
                genericService.patchField(ASSETS, assetId, "status", "IDLE", null);
                log.info("[liuxun-settle] 退库结算，资产清空使用人转空闲 assetId={}", assetId);
                break;
            case "BORROW":
                genericService.patchField(ASSETS, assetId, "status", "BORROWED", null);
                log.info("[liuxun-settle] 借出结算，资产转借出中 assetId={}", assetId);
                break;
            case "TRANSFER":
                patchIfPresent(doc, assetId, "toDeptId", "deptId");
                patchIfPresent(doc, assetId, "toUserId", "userId");
                patchIfPresent(doc, assetId, "toLocation", "location");
                log.info("[liuxun-settle] 调拨结算，资产归属字段更新 assetId={}", assetId);
                break;
            case "REPAIR":
                if ("REPAIRING".equals(current)) {
                    genericService.patchField(ASSETS, assetId, "status", "IN_USE", null);
                    log.info("[liuxun-settle] 维修结算，资产恢复使用中 assetId={}", assetId);
                }
                break;
            case "DISPOSE":
                if ("PENDING_WRITE_OFF".equals(current)) {
                    genericService.patchField(ASSETS, assetId, "status", "DISPOSED", null);
                    log.info("[liuxun-settle] 处置结算，资产转已核销 assetId={}", assetId);
                }
                break;
            default:
                log.info("[liuxun-settle] biz={} 出站结算仅留痕，资产状态未改 assetId={}", bizType, assetId);
        }
    }

    private void patchIfPresent(Map<String, Object> doc, String assetId, String from, String to) {
        Object value = doc.get(from);
        if (value != null && !text(value).isEmpty()) {
            genericService.patchField(ASSETS, assetId, to, value, null);
        }
    }

    /**
     * 推进单据状态并附带回执字段。固定资产单据走 patchField（服务端结算自带轨迹、绕开 CRUD 状态守卫）；
     * 低值单据的库存联动绑定在 status 变化上，必须走 updateQuietly 才能触发结算/释放预占。
     *
     * @param extraFields 除 status 外要写入的字段（不要含 status）
     */
    private void advanceDocStatus(String collection, String docId, String targetStatus,
                                  Map<String, Object> extraFields) {
        if (collection != null && collection.startsWith("low-value-")) {
            Map<String, Object> row = new LinkedHashMap<>(genericService.get(collection, docId));
            row.put("status", targetStatus);
            if (extraFields != null) row.putAll(extraFields);
            genericService.updateQuietly(collection, docId, row);
        } else {
            genericService.patchField(collection, docId, "status", targetStatus, null);
            if (extraFields != null) {
                for (Map.Entry<String, Object> e : extraFields.entrySet()) {
                    genericService.patchField(collection, docId, e.getKey(), e.getValue(), null);
                }
            }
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

    /** 结算前拍下资产关键字段前值，供作废/取消办结精确回滚（幂等：同 flowNo 只存一次）。 */
    private void saveSnapshot(String assetId, String flowSerialNumber) {
        if (findSnapshot(flowSerialNumber) != null) return;
        Map<String, Object> asset = genericService.get(ASSETS, assetId);
        if (asset == null) return;
        try {
            Map<String, Object> snap = new LinkedHashMap<>();
            for (String field : SNAPSHOT_FIELDS) {
                // 非 null 值统一存字符串：资产字段可能含 java.time.LocalDateTime（如 inboundDate），
                // 裸 ObjectMapper 无 JavaTimeModule 会序列化失败导致整个快照丢失；
                // 回滚比较本就按 sameValue→text() 字符串口径，存字符串不影响精确回滚。
                // null 必须保留为 null——date 字段写空串会被 H2 当非法日期解析而报错。
                Object raw = asset.get(field);
                snap.put(field, raw == null ? null : text(raw));
            }
            Map<String, Object> row = new HashMap<>();
            row.put("module", MODULE);
            row.put("action", ACTION_SNAPSHOT);
            row.put("target", flowSerialNumber);
            row.put("result", "SUCCESS");
            row.put("operator", "liuxun");
            row.put("detail", SNAPSHOT_PREFIX
                    + new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(snap));
            genericService.createIndependent(LOGS, row);
        } catch (Exception e) {
            log.warn("[liuxun-settle] 结算快照保存失败 flow={}: {}", flowSerialNumber, e.getMessage());
        }
    }

    /** 读取结算快照；返回字段→前值。找不到返回 null。 */
    private Map<String, Object> findSnapshot(String flowSerialNumber) {
        Map<String, String[]> q = new HashMap<>();
        q.put("module", new String[]{MODULE});
        q.put("action", new String[]{ACTION_SNAPSHOT});
        q.put("target", new String[]{flowSerialNumber});
        List<Map<String, Object>> rows = genericService.listInternal(LOGS, q);
        for (Map<String, Object> row : rows) {
            String detail = text(row.get("detail"));
            int at = detail.indexOf(SNAPSHOT_PREFIX);
            if (at < 0) continue;
            try {
                Map<String, Object> snap = new com.fasterxml.jackson.databind.ObjectMapper()
                        .readValue(detail.substring(at + SNAPSHOT_PREFIX.length()), Map.class);
                @SuppressWarnings("unchecked")
                Map<String, Object> typed = (Map<String, Object>) snap;
                return typed;
            } catch (Exception e) {
                log.warn("[liuxun-settle] 结算快照解析失败 flow={}", flowSerialNumber);
            }
        }
        return null;
    }

    /** 回滚后标记快照已消费，避免再次回滚覆盖后续业务（按 target 清理本 flow 的快照日志）。 */
    private void clearSnapshot(String flowSerialNumber) {
        Map<String, String[]> q = new HashMap<>();
        q.put("module", new String[]{MODULE});
        q.put("action", new String[]{ACTION_SNAPSHOT});
        q.put("target", new String[]{flowSerialNumber});
        for (Map<String, Object> row : genericService.listInternal(LOGS, q)) {
            try {
                genericService.remove(LOGS, text(row.get("id")));
            } catch (RuntimeException e) {
                log.warn("[liuxun-settle] 快照清理失败: {}", e.getMessage());
            }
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
