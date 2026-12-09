package com.fams.module.liuxun;

import com.fams.common.ApiException;
import com.fams.common.ErrorCode;
import com.fams.contract.EnumCatalog;
import com.fams.engine.GenericService;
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
 * 柳讯审批完结后的入库直落（阶段二）。
 *
 * <p>口径：柳讯审批即终态，本地不再走 WF1。校验通过后同步建卡 + 建入库单（DONE）
 * + 写一条终态审批记录，全部在同一事务内；失败整体回滚、不留半成品。</p>
 *
 * <p>幂等按 flowSerialNumber：结果（资产编码 + 入库单号 + 卡片 id）以结构化前缀写进
 * operation-logs.detail，重复推送直接解析返回首次结果，不重复建卡。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LiuxunInboundLandingService {

    private static final String ASSETS = "fixed-assets";
    private static final String DOC_INBOUND = "fixed-asset-doc-lists-inbound";
    private static final String APPROVALS = "fixed-asset-doc-approvals";
    private static final String LOGS = "operation-logs";
    private static final String MODULE = "柳讯审批";
    private static final String ACTION = "流程完成推送";
    private static final String RESULT_PREFIX = "LIUXUN_RESULT::";
    private static final String DEFAULT_CODE_PREFIX = "GD";
    private static final String CODE_PREFIX_PARAM = "sys.asset.code.prefix";

    private final GenericService genericService;
    private final EnumCatalog enumCatalog;

    /** 落账结果 */
    public static class LandingResult {
        private final String docCode;
        private final List<Map<String, Object>> items;

        public LandingResult(String docCode, List<Map<String, Object>> items) {
            this.docCode = docCode;
            this.items = items;
        }

        public String getDocCode() { return docCode; }
        public List<Map<String, Object>> getItems() { return items; }
    }

    @Transactional
    public LandingResult land(String flowSerialNumber, Map<String, Object> payload,
                              List<Map<String, Object>> lines, String applicantPhone) {
        // 1) 幂等：已有结果直接返回
        LandingResult existing = findResult(flowSerialNumber);
        if (existing != null) {
            log.info("[liuxun-landing] 幂等命中，返回首次结果: {}", flowSerialNumber);
            return existing;
        }

        // 2) 校验明细
        if (lines == null || lines.isEmpty()) {
            throw new ApiException(ErrorCode.BAD_REQUEST, "入库明细 items 不能为空");
        }

        // 3) 组织/用户：按申请人手机号定位用户，优先取【主职岗位】的公司/部门（一人多岗口径）
        String userId = userIdByPhone(applicantPhone);
        String companyId = "";
        String deptId = "";
        if (!userId.isEmpty()) {
            Map<String, Object> primary = primaryOrgOf(userId);
            companyId = text(primary.get("companyId"));
            deptId = text(primary.get("deptId"));
        }
        // 主职没有公司时，退回按公司名匹配（柳讯传了且能匹配才用）
        if (companyId.isEmpty()) {
            companyId = orgIdByName("org-companies", "name", text(payload.get("companyName")));
        }
        if (deptId.isEmpty()) {
            deptId = orgIdByName("org-departments", "name", text(payload.get("deptName")));
        }
        // 购(建)时间兜底：优先申请日期 applyDate，其次当日（柳讯明细通常不传日期）
        String fallbackDate = text(payload.get("applyDate"));
        if (fallbackDate.isEmpty()) {
            fallbackDate = LocalDate.now().toString();
        }

        // 4) 逐条建卡 + 建入库单
        List<Map<String, Object>> resultItems = new ArrayList<>();
        List<String> docCodes = new ArrayList<>();
        String codePrefix = codePrefix();
        for (Map<String, Object> line : lines) {
            String assetName = text(line.get("assetName"));
            if (assetName.isEmpty()) {
                throw new ApiException(ErrorCode.BAD_REQUEST, "入库明细缺少资产名称");
            }
            String categoryCode = enumCatalog.codeByLabel("ASSET_CATEGORY", text(line.get("assetCategory")));
            if (categoryCode.isEmpty()) {
                throw new ApiException(ErrorCode.BAD_REQUEST, "资产类别无效：" + text(line.get("assetCategory")));
            }
            int qty = parseQty(text(line.get("inboundQty")));
            boolean split = parseBool(line.get("splitByQty"), true);
            String sourceCode = text(line.get("sourceAssetCode"));
            double unitPrice = parseAmount(line.get("unitPrice"));

            int cards = split ? Math.max(1, qty) : 1;
            for (int c = 0; c < cards; c++) {
                String code = sourceCode.isEmpty() ? nextAssetCode(codePrefix) : sourceCode;
                // 写系统字段（与 fixed-assets 契约一致），保留台账全部字段；柳讯未传的留空/默认值
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("code", code);
                body.put("name", assetName);
                body.put("category", categoryCode);
                body.put("brand", text(line.get("brand")));
                body.put("model", text(line.containsKey("specModel") ? line.get("specModel") : line.get("model")));
                body.put("location", text(line.get("location")));
                String purchaseDate = text(line.get("purchaseDate"));
                String inboundDate = text(line.get("inboundDate"));
                body.put("purchaseDate", purchaseDate.isEmpty() ? fallbackDate : purchaseDate);
                body.put("inboundDate", inboundDate.isEmpty() ? fallbackDate : inboundDate);
                body.put("amount", unitPrice);
                body.put("original", unitPrice);
                body.put("net", unitPrice);
                body.put("status", "IDLE");
                body.put("depreciate", parseBool(line.get("generateCard"), true));
                body.put("purchaseMode", text(line.get("purchaseMode")).isEmpty()
                        ? "PURCHASE" : text(line.get("purchaseMode")));
                body.put("leaseMonths", parseIntOrDefault(text(line.get("leaseMonths")), 0));
                body.put("sourceTag", "柳讯入库");
                if (!companyId.isEmpty()) body.put("companyId", companyId);
                if (!deptId.isEmpty()) body.put("deptId", deptId);
                if (!userId.isEmpty()) body.put("userId", userId);

                Map<String, Object> saved = genericService.create(ASSETS, body);
                String savedCode = text(saved.get("code"));
                String savedId = text(saved.get("id"));

                String docCode = nextDocCode();
                Map<String, Object> doc = new LinkedHashMap<>();
                doc.put("code", docCode);
                doc.put("name", assetName + "入库");
                doc.put("assetId", savedId);
                doc.put("status", "DONE");
                doc.put("finishTime", LocalDateTime.now());
                if (!companyId.isEmpty()) doc.put("companyId", companyId);
                if (!userId.isEmpty()) doc.put("creatorId", userId);
                doc.put("remark", "柳讯审批 " + flowSerialNumber + " 流程完成直落");
                genericService.create(DOC_INBOUND, doc);
                docCodes.add(docCode);

                Map<String, Object> item = new LinkedHashMap<>();
                item.put("assetName", assetName);
                item.put("assetCode", savedCode.isEmpty() ? code : savedCode);
                resultItems.add(item);
            }
        }

        // 5) 审批记录（一条汇总终态）
        writeApproval(flowSerialNumber, resultItems, userId);

        // 6) 保存幂等结果
        String docCode = docCodes.isEmpty() ? "" : docCodes.get(0);
        saveResult(flowSerialNumber, docCode, resultItems);

        log.info("[liuxun-landing] 落账完成: {} 明细 {} 条 卡片 {} 张",
                flowSerialNumber, lines.size(), resultItems.size());
        return new LandingResult(docCode, resultItems);
    }

    /** 幂等查询：从 operation-logs.detail 解析 LIUXUN_RESULT:: 前缀 */
    private LandingResult findResult(String flowSerialNumber) {
        Map<String, String[]> q = new HashMap<>();
        q.put("module", new String[]{MODULE});
        q.put("action", new String[]{ACTION});
        q.put("target", new String[]{flowSerialNumber});
        List<Map<String, Object>> rows = genericService.list(LOGS, q);
        for (Map<String, Object> row : rows) {
            String detail = text(row.get("detail"));
            int at = detail.indexOf(RESULT_PREFIX);
            if (at < 0) continue;
            String json = detail.substring(at + RESULT_PREFIX.length());
            try {
                Map<String, Object> parsed = new com.fasterxml.jackson.databind.ObjectMapper()
                        .readValue(json, Map.class);
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> items = (List<Map<String, Object>>) parsed.get("items");
                return new LandingResult(text(parsed.get("docCode")), items == null ? Collections.emptyList() : items);
            } catch (Exception e) {
                log.warn("[liuxun-landing] 幂等结果解析失败: {}", flowSerialNumber);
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
            row.put("detail", RESULT_PREFIX + new com.fasterxml.jackson.databind.ObjectMapper()
                    .writeValueAsString(result));
            genericService.createIndependent(LOGS, row);
        } catch (Exception e) {
            log.warn("[liuxun-landing] 幂等结果保存失败: {}", e.getMessage());
        }
    }

    private void writeApproval(String flowSerialNumber, List<Map<String, Object>> items, String userId) {
        try {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("docKey", "inbound");
            row.put("docId", flowSerialNumber);
            row.put("docCode", flowSerialNumber);
            row.put("bizType", "INBOUND");
            row.put("stepKey", "liuxun-flow-complete");
            row.put("stepName", "柳讯流程完成");
            row.put("result", "AGREE");
            row.put("comment", "柳讯审批完成，资产入库 " + items.size() + " 项");
            // approverId 是可空外键：无本地用户时留空，不要写 "liuxun" 这种假 id（会触发引用校验失败）
            if (!userId.isEmpty()) {
                row.put("approverId", userId);
            }
            row.put("approverName", "柳讯审批");
            row.put("time", LocalDateTime.now());
            genericService.createIndependent(APPROVALS, row);
        } catch (RuntimeException e) {
            log.warn("[liuxun-landing] 审批记录写入失败: {}", e.getMessage());
        }
    }

    private String orgIdByName(String key, String field, String name) {
        if (name.isEmpty()) return "";
        Map<String, String[]> q = new HashMap<>();
        q.put(field, new String[]{name});
        List<Map<String, Object>> rows = genericService.list(key, q);
        return rows.isEmpty() ? "" : text(rows.get(0).get("id"));
    }

    /** 按手机号定位用户：柳讯用户在生产以手机号为 username，种子数据可能在 phone 字段，两者都查 */
    private String userIdByPhone(String phone) {
        String normalized = normalizePhone(phone);
        if (normalized.isEmpty()) return "";
        for (String field : new String[]{"username", "phone"}) {
            Map<String, String[]> q = new HashMap<>();
            q.put(field, new String[]{normalized});
            List<Map<String, Object>> rows = genericService.list("org-users", q);
            if (!rows.isEmpty()) {
                return text(rows.get(0).get("id"));
            }
        }
        return "";
    }

    /** 柳讯申请人手机号可能带 +86/0086/空格/横杠，统一成 11 位本地手机号再查用户 */
    private static String normalizePhone(String raw) {
        if (raw == null) return "";
        String digits = raw.trim().replaceAll("[^0-9]", "");
        if (digits.length() == 13 && digits.startsWith("86")) {
            return digits.substring(2);
        }
        if (digits.length() == 14 && digits.startsWith("0086")) {
            return digits.substring(4);
        }
        return digits;
    }

    /** 取用户【主职岗位】的公司/部门（isPrimary=true）；无主职岗位时回退用户主记录的 companyId/deptId */
    private Map<String, Object> primaryOrgOf(String userId) {
        Map<String, Object> org = new HashMap<>();
        for (Map<String, Object> pos : genericService.positionsOfUser(userId)) {
            if (Boolean.TRUE.equals(com.fams.engine.RowCodec.toBoolean(pos.get("isPrimary")))) {
                org.put("companyId", text(pos.get("companyId")));
                org.put("deptId", text(pos.get("deptId")));
                return org;
            }
        }
        // 无主职岗位：回退用户主记录（org-users.companyId 必填）
        Map<String, String[]> q = new HashMap<>();
        q.put("id", new String[]{userId});
        List<Map<String, Object>> users = genericService.list("org-users", q);
        if (!users.isEmpty()) {
            org.put("companyId", text(users.get(0).get("companyId")));
            org.put("deptId", text(users.get(0).get("deptId")));
        }
        return org;
    }

    private String codePrefix() {
        Map<String, String[]> q = new HashMap<>();
        q.put("key", new String[]{CODE_PREFIX_PARAM});
        List<Map<String, Object>> rows = genericService.list("system-params", q);
        if (!rows.isEmpty()) {
            String v = text(rows.get(0).get("value"));
            if (!v.isEmpty()) return v;
        }
        return DEFAULT_CODE_PREFIX;
    }

    private String nextAssetCode(String prefix) {
        String yearPrefix = prefix + LocalDate.now().getYear();
        List<Map<String, Object>> all = genericService.list(ASSETS, new HashMap<>());
        int max = 0;
        for (Map<String, Object> a : all) {
            String code = text(a.get("code"));
            if (code.startsWith(yearPrefix) && code.length() > yearPrefix.length()) {
                try {
                    max = Math.max(max, Integer.parseInt(code.substring(yearPrefix.length())));
                } catch (NumberFormatException ignored) { }
            }
        }
        return yearPrefix + String.format("%04d", max + 1);
    }

    private String nextDocCode() {
        String prefix = "RK" + LocalDate.now().getYear();
        List<Map<String, Object>> all = genericService.list(DOC_INBOUND, new HashMap<>());
        int max = 0;
        for (Map<String, Object> d : all) {
            String code = text(d.get("code"));
            if (code.startsWith(prefix) && code.length() > prefix.length()) {
                try {
                    max = Math.max(max, Integer.parseInt(code.substring(prefix.length())));
                } catch (NumberFormatException ignored) { }
            }
        }
        return prefix + String.format("%04d", max + 1);
    }

    private int parseQty(String value) {
        return Math.max(1, parseIntOrDefault(value, 1));
    }

    private int parseIntOrDefault(String value, int fallback) {
        try {
            return value.isEmpty() ? fallback : Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private double parseAmount(Object value) {
        try {
            return Double.parseDouble(text(value));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private boolean parseBool(Object value, boolean fallback) {
        if (value == null) return fallback;
        String v = text(value);
        if (v.isEmpty()) return fallback;
        return Boolean.parseBoolean(v);
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
