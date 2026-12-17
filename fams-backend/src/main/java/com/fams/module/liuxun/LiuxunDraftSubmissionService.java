package com.fams.module.liuxun;

import com.fams.common.ApiException;
import com.fams.common.ErrorCode;
import com.fams.contract.EnumCatalog;
import com.fams.engine.GenericService;
import com.fams.security.AuthContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 我方发起 → 柳讯草稿（P3-A）。
 *
 * <p>本类只负责把本地业务单据渲染成柳讯 formData 并调用草稿接口；
 * 不推动本地审批状态、不落账。真实联调前必须有对应 docType 的 formJson 映射；
 * mock 模式允许用通用控件跑通链路。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LiuxunDraftSubmissionService {

    private static final String ORG_USERS = "org-users";
    private static final String ASSETS = "fixed-assets";
    private static final String LOW_VALUE_ITEMS = "low-value-items";
    private static final String COMPANIES = "org-companies";
    private static final String DEPARTMENTS = "org-departments";

    private final GenericService genericService;
    private final EnumCatalog enumCatalog;
    private final LiuxunProperties properties;
    private final LiuxunDraftClient draftClient;
    private final ObjectMapper objectMapper;

    /** P3-A 表单映射注册表。柳讯给 formJson 后按 docType 登记真实映射。 */
    private final Map<String, FormMapping> mappings = new LinkedHashMap<String, FormMapping>() {{
        put("INBOUND", FormMapping.inbound());
        put("DISPATCH", FormMapping.dispatch());
        put("RETURN", FormMapping.returnDoc());
        put("REPAIR", FormMapping.repairDoc());
        put("LV_RETURN", FormMapping.lowValueReturn());
    }};

    /**
     * 按 docType 读 system-params 中的柳讯流程配置，覆盖映射默认值（admin 在系统参数页改完即时生效）。
     * key 约定：sys.liuxun.flow.{DOCTYPE}=flowId；sys.liuxun.version.{DOCTYPE}=flowVersionId（空=不传）。
     * 读不到/非法一律回退映射默认值，保证老库与 mock 行为不变。
     */
    private FormMapping applyFlowConfig(FormMapping mapping, String bizType) {
        if (mapping == null || bizType == null) return mapping;
        String type = bizType.toUpperCase();
        Map<String, String> params = readSysParams();
        Long flowId = parsePositive(params.get("sys.liuxun.flow." + type));
        Integer version = parseVersion(params.get("sys.liuxun.version." + type));
        if (flowId == null && version == null) return mapping;
        return mapping.withFlow(flowId == null ? mapping.flowId : flowId,
                params.containsKey("sys.liuxun.version." + type) ? version : mapping.flowVersionId);
    }

    /** 实时读系统参数（与 ApprovalModeGuard 同口径，不缓存），读失败按空处理。 */
    private Map<String, String> readSysParams() {
        Map<String, String> values = new HashMap<>();
        try {
            List<Map<String, Object>> rows = genericService.list("system-params", new HashMap<String, String[]>());
            if (rows == null) return values;
            for (Map<String, Object> row : rows) {
                if (row == null || row.get("key") == null) continue;
                Object v = row.get("value");
                values.put(String.valueOf(row.get("key")), v == null ? "" : String.valueOf(v).trim());
            }
        } catch (RuntimeException e) {
            log.warn("[liuxun-draft] 读取 system-params 失败，flowId 用映射默认值：{}", e.getMessage());
        }
        return values;
    }

    private static Long parsePositive(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        try {
            long v = Long.parseLong(raw.trim());
            return v > 0 ? v : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Integer parseVersion(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;  // 空=不传
        try {
            return Integer.valueOf(raw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 创建草稿，返回草稿 id / 流程预编码 / 页面链接。 */
    public LiuxunDraftClient.DraftResult createDraft(String collection, String bizType, Map<String, Object> doc) {
        FormMapping mapping = applyFlowConfig(mappings.get(bizType), bizType);
        if (mapping == null) {
            if (properties.isMock()) {
                mapping = FormMapping.mockOnly(1000L, 1);
            } else {
                throw new ApiException(ErrorCode.BAD_REQUEST,
                        "单据类型 " + bizType + " 尚未配置柳讯表单字段，请提供 formJson 后再联调");
            }
        }
        if (mapping.mockOnly && !properties.isMock()) {
            throw new ApiException(ErrorCode.BAD_REQUEST,
                    "单据类型 " + bizType + " 的柳讯表单字段尚未配置，请提供 formJson 后再联调");
        }

        LiuxunApprovalPayload payload = buildPayload(bizType, doc);
        long liuxunUserId = draftClient.resolveUserId(payload.getApplicantPhone());
        String formData = renderFormData(mapping, payload, liuxunUserId);
        return draftClient.saveDraft(liuxunUserId, mapping.flowId, mapping.flowVersionId, formData);
    }

    /** 构建基础载荷 + 明细。 */
    public LiuxunApprovalPayload buildPayload(String bizType, Map<String, Object> doc) {
        String creatorId = text(doc.get("creatorId"));
        Map<String, Object> creator = safeGet(ORG_USERS, creatorId);
        String applicantPhone = normalizePhone(firstNotBlank(
                text(creator.get("phone")), text(creator.get("username"))));
        if (applicantPhone.isEmpty()) {
            throw new ApiException(ErrorCode.BAD_REQUEST, "发起人缺少手机号，无法创建柳讯草稿");
        }

        Map<String, Object> asset = safeGet(ASSETS, text(doc.get("assetId")));
        String companyId = firstNotBlank(text(doc.get("companyId")), text(asset.get("companyId")),
                text(creator.get("companyId")));
        String deptId = firstNotBlank(text(creator.get("deptId")), text(asset.get("deptId")),
                text(doc.get("deptId")));
        String docCode = firstNotBlank(text(doc.get("code")), text(doc.get("docNo")));

        LiuxunApprovalPayload payload = LiuxunApprovalPayload.builder()
                .docType(bizType == null ? "" : bizType.toUpperCase())
                .localDocCode(docCode)
                .approvalSource("LIUXUN")
                .title(firstNotBlank(text(doc.get("name")), docCode + " 审批"))
                .applicantPhone(applicantPhone)
                .applicantName(text(creator.get("name")))
                .companyId(companyId)
                .companyName(nameOf(COMPANIES, companyId))
                .deptId(deptId)
                .deptName(nameOf(DEPARTMENTS, deptId))
                .positionId(currentPositionId())
                .applyDate(LocalDate.now().toString())
                .remark(text(doc.get("remark")))
                .items(new ArrayList<>())
                .build();

        if ("INBOUND".equals(payload.getDocType())) {
            payload.getItems().add(inboundItem(docCode, asset, payload.getRemark()));
        } else if ("DISPATCH".equals(payload.getDocType())) {
            payload.getItems().add(dispatchItem(docCode, asset, doc));
        } else if ("RETURN".equals(payload.getDocType())) {
            // 退库 formJson（flowId=261）明细列与派发一致，仅首列标题为“退货单编号”
            payload.getItems().add(dispatchItem(docCode, asset, doc));
        } else if ("REPAIR".equals(payload.getDocType())) {
            // 维修 formJson（flowId=262）明细仅 4 列：单号/资产编码/资产名称/备注
            payload.getItems().add(repairItem(docCode, asset, doc));
        } else if ("LV_RETURN".equals(payload.getDocType())) {
            // 低值退库 formJson（flowId=263）：物品来自 low-value-items + doc 快照，7 列含数量
            payload.getItems().add(lowValueReturnItem(docCode, doc));
        } else {
            payload.getItems().add(genericItem(docCode, asset, doc));
        }
        return payload;
    }

    /**
     * 按 formJson 映射渲染 formData。
     *
     * <p>控件集合完全由 FormMapping 声明，不再按单据是否 mock 硬编码——入库单独有的
     * 「是否生成资产卡片/按到货数量拆分」单选由 inboundExtras 标志控制，派发表单没有这两个控件。
     * 这样新增单据只需登记一份映射，不会出现「草稿建成功但字段落不到控件」的静默失败。</p>
     */
    public String renderFormData(FormMapping mapping, LiuxunApprovalPayload payload, long liuxunUserId) {
        List<Map<String, Object>> controls = new ArrayList<>();
        controls.add(control(mapping.titleField, "text_single_line", mapping.titleControlId,
                "标题", payload.getTitle()));
        controls.add(control(mapping.categoryField, "option_dropdown", mapping.categoryControlId,
                "类别", option(payload.getDocType(), categoryLabel(payload.getDocType()))));
        controls.add(control(mapping.applicantField, "business_contact", mapping.applicantControlId,
                "申请人", java.util.Collections.singletonList(contact(liuxunUserId, payload))));
        controls.add(control(mapping.deptField, "business_org", mapping.deptControlId,
                "申请部门", java.util.Collections.singletonList(org(payload))));
        controls.add(control(mapping.dateField, "date_single", mapping.dateControlId,
                "申请日期", payload.getApplyDate()));

        if (mapping.inboundExtras) {
            controls.add(control("lxvgfvpSDi", "option_radio", "55317691",
                    "是否生成资产卡片", option("1", "是")));
            controls.add(control("lxrilqCDwx", "option_radio", "99631618",
                    "资产卡片是否按到货数量拆分", option("2", "否")));
        }
        if (!mapping.remarkField.isEmpty()) {
            controls.add(control(mapping.remarkField, "text_multi_line", mapping.remarkControlId,
                    "说明", payload.getRemark()));
        }
        controls.add(control(mapping.detailField, "advanced_table", mapping.detailControlId,
                mapping.detailTitle, payload.getItems()));

        try {
            return objectMapper.writeValueAsString(controls);
        } catch (Exception e) {
            throw new ApiException(ErrorCode.SERVER, "柳讯 formData 序列化失败：" + e.getMessage());
        }
    }

    private Map<String, Object> inboundItem(String docCode, Map<String, Object> asset, String remark) {
        String category = text(asset.get("category"));
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("lxfeGTMtYc", docCode);
        row.put("lxWtyJSAgU", text(asset.get("name")));
        row.put("lxxJxwRthe", text(asset.get("code")));
        row.put("lxpbMeEtgy", option(category, enumCatalog.label("ASSET_CATEGORY", category)));
        row.put("lxuDNMUtJU", "1");
        row.put("lxNIvxoPtO", "1");
        row.put("lxRdOLTrKb", "1");
        row.put("lxbJkLxDjH", numberText(asset.get("original")));
        row.put("lxOlpCUDHb", "");
        row.put("lxQZQyYmEM", "");
        row.put("lxbgyXoILh", "");
        row.put("lxDYTdfkPy", remark == null ? "" : remark);
        return row;
    }

    /**
     * 派发单明细行：按柳讯派发表 formJson 列 field 写入（见《派发单配置说明》3.3 节）。
     * 使用部门是 business_org 控件，value 必须为组织对象数组；领用人手机号从实际领用人账号取。
     */
    private Map<String, Object> dispatchItem(String docCode, Map<String, Object> asset, Map<String, Object> doc) {
        String receiverId = text(doc.get("receiverId"));
        Map<String, Object> receiver = safeGet(ORG_USERS, receiverId);
        String receiverPhone = normalizePhone(firstNotBlank(
                text(receiver.get("phone")), text(receiver.get("username"))));
        String targetDeptId = firstNotBlank(text(doc.get("deptId")), text(asset.get("deptId")));

        Map<String, Object> dept = new LinkedHashMap<>();
        dept.put("id", targetDeptId);
        dept.put("name", nameOf(DEPARTMENTS, targetDeptId));

        Map<String, Object> row = new LinkedHashMap<>();
        row.put("lxCsDEyfyn", docCode);                                   // 申请单编号（关联兜底键）
        row.put("lxxJxwRthe", text(asset.get("code")));                    // 资产编码
        row.put("lxDKhqKiIh", text(asset.get("name")));                    // 资产名称
        row.put("lxkPMOWwTp", receiverPhone);                              // 实际领用人手机号
        row.put("lxRJKtiwKH", java.util.Collections.singletonList(dept));  // 使用部门（business_org 组织数组）
        row.put("lxeQwOMjcT", text(doc.get("remark")));                    // 备注
        return row;
    }

    /**
     * 维修单明细行：按维修 formJson（flowId=262）的 4 列 field 写入。
     * 维修表没有领用人手机号/使用部门列，只有单号、资产编码、资产名称、备注。
     */
    private Map<String, Object> repairItem(String docCode, Map<String, Object> asset, Map<String, Object> doc) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("lxCsDEyfyn", docCode);                        // 维修单编号
        row.put("lxxJxwRthe", text(asset.get("code")));         // 资产编码（assetCode 关联兜底键）
        row.put("lxDKhqKiIh", text(asset.get("name")));         // 资产名称
        row.put("lxeQwOMjcT", text(doc.get("remark")));         // 备注
        return row;
    }

    /**
     * 低值退库明细行：按 formJson（flowId=263）的 7 列 field 写入。
     * 物品来自 low-value-items（按 itemId 取编码），名称/数量取单据快照；无 receiverId 时手机号留空。
     */
    private Map<String, Object> lowValueReturnItem(String docCode, Map<String, Object> doc) {
        Map<String, Object> item = safeGet(LOW_VALUE_ITEMS, text(doc.get("itemId")));
        String targetDeptId = firstNotBlank(text(doc.get("deptId")), text(item.get("deptId")));
        Map<String, Object> dept = new LinkedHashMap<>();
        dept.put("id", targetDeptId);
        dept.put("name", nameOf(DEPARTMENTS, targetDeptId));

        Map<String, Object> row = new LinkedHashMap<>();
        row.put("lxCsDEyfyn", docCode);                                          // 低值退库单编号
        row.put("lxxJxwRthe", text(item.get("code")));                            // 低值物品编码
        row.put("lxDKhqKiIh", firstNotBlank(text(doc.get("itemName")), text(item.get("name")))); // 物品名称
        row.put("lxdYcxEOCg", numberText(doc.get("quantity")));                    // 资产数量
        row.put("lxkPMOWwTp", receiverPhone(doc));                                // 实际领用人手机号（可能为空）
        row.put("lxRJKtiwKH", java.util.Collections.singletonList(dept));         // 使用部门（组织数组）
        row.put("lxeQwOMjcT", text(doc.get("remark")));                            // 备注
        return row;
    }

    /** 从 doc.receiverId 取领用人账号手机号（低值退库单据未必带，取不到返回空串）。 */
    private String receiverPhone(Map<String, Object> doc) {
        String receiverId = text(doc.get("receiverId"));
        if (receiverId.isEmpty()) return "";
        Map<String, Object> receiver = safeGet(ORG_USERS, receiverId);
        return normalizePhone(firstNotBlank(text(receiver.get("phone")), text(receiver.get("username"))));
    }

    private Map<String, Object> genericItem(String docCode, Map<String, Object> asset, Map<String, Object> doc) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("localDocCode", docCode);
        row.put("assetCode", text(asset.get("code")));
        row.put("assetName", text(asset.get("name")));
        row.put("receiverId", text(doc.get("receiverId")));
        row.put("deptId", text(doc.get("deptId")));
        row.put("quantity", "1");
        row.put("remark", text(doc.get("remark")));
        return row;
    }

    private Map<String, Object> contact(long userId, LiuxunApprovalPayload payload) {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("userId", userId);
        c.put("realName", payload.getApplicantName());
        c.put("userName", payload.getApplicantPhone());
        c.put("mobile", payload.getApplicantPhone());
        return c;
    }

    private Map<String, Object> org(LiuxunApprovalPayload payload) {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("id", payload.getDeptId());
        o.put("name", payload.getDeptName());
        return o;
    }

    private static Map<String, Object> control(String field, String control, String controlId,
                                               String title, Object value) {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("field", field);
        c.put("control", control);
        c.put("controlId", controlId);
        c.put("title", title);
        c.put("value", value);
        return c;
    }

    private static Map<String, Object> option(String value, String label) {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("value", value);
        o.put("label", label);
        return o;
    }

    private static String categoryLabel(String docType) {
        if ("INBOUND".equals(docType)) return "入库";
        if ("DISPATCH".equals(docType)) return "派发";
        if ("RETURN".equals(docType)) return "退库";
        if ("BORROW".equals(docType)) return "借出";
        if ("TRANSFER".equals(docType)) return "调拨";
        if ("REPAIR".equals(docType)) return "维修";
        if ("DISPOSE".equals(docType)) return "处置";
        if ("INVENTORY".equals(docType)) return "盘点";
        return docType;
    }

    private Map<String, Object> safeGet(String key, String id) {
        if (id == null || id.trim().isEmpty()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, Object> row = genericService.get(key, id);
            return row == null ? new LinkedHashMap<>() : row;
        } catch (RuntimeException e) {
            log.warn("[liuxun-draft] 读取 {}#{} 失败：{}", key, id, e.getMessage());
            return new LinkedHashMap<>();
        }
    }

    private String nameOf(String collection, String id) {
        return text(safeGet(collection, id).get("name"));
    }

    private String currentPositionId() {
        return AuthContext.current() == null ? "" : text(AuthContext.current().getPositionId());
    }

    private static String normalizePhone(String raw) {
        String digits = raw == null ? "" : raw.replaceAll("[^0-9]", "");
        if (digits.length() == 13 && digits.startsWith("86")) return digits.substring(2);
        if (digits.length() == 14 && digits.startsWith("0086")) return digits.substring(4);
        return digits;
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

    private static String numberText(Object value) {
        if (value == null) return "";
        if (value instanceof Double) {
            double d = (Double) value;
            return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
        }
        return String.valueOf(value).trim();
    }

    /** 表单映射注册表项：字段取自柳讯 formJson，控件集合由标志位声明。 */
    public static class FormMapping {
        private final long flowId;
        private final Integer flowVersionId;
        private final boolean mockOnly;
        private final String titleField;
        private final String categoryField;
        private final String applicantField;
        private final String deptField;
        private final String dateField;
        private final String detailField;
        private final String titleControlId;
        private final String categoryControlId;
        private final String applicantControlId;
        private final String deptControlId;
        private final String dateControlId;
        private final String detailControlId;
        private final String detailTitle;
        private final String remarkField;
        private final String remarkControlId;
        private final boolean inboundExtras;

        private FormMapping(long flowId, Integer flowVersionId, boolean mockOnly,
                            String titleField, String categoryField, String applicantField,
                            String deptField, String dateField, String detailField,
                            String titleControlId, String categoryControlId, String applicantControlId,
                            String deptControlId, String dateControlId, String detailControlId,
                            String detailTitle, String remarkField, String remarkControlId,
                            boolean inboundExtras) {
            this.flowId = flowId;
            this.flowVersionId = flowVersionId;
            this.mockOnly = mockOnly;
            this.titleField = titleField;
            this.categoryField = categoryField;
            this.applicantField = applicantField;
            this.deptField = deptField;
            this.dateField = dateField;
            this.detailField = detailField;
            this.titleControlId = titleControlId;
            this.categoryControlId = categoryControlId;
            this.applicantControlId = applicantControlId;
            this.deptControlId = deptControlId;
            this.dateControlId = dateControlId;
            this.detailControlId = detailControlId;
            this.detailTitle = detailTitle;
            this.remarkField = remarkField == null ? "" : remarkField;
            this.remarkControlId = remarkControlId == null ? "" : remarkControlId;
            this.inboundExtras = inboundExtras;
        }

        /** 返回仅 flowId/flowVersionId 不同的副本，保持原注册表项不可变、线程安全。 */
        FormMapping withFlow(long newFlowId, Integer newVersion) {
            return new FormMapping(newFlowId, newVersion, mockOnly,
                    titleField, categoryField, applicantField, deptField, dateField, detailField,
                    titleControlId, categoryControlId, applicantControlId, deptControlId, dateControlId,
                    detailControlId, detailTitle, remarkField, remarkControlId, inboundExtras);
        }

        /** 入库单 V2 映射（flowId=254）：含「生成卡片/按到货拆分」两个专属单选。 */
        static FormMapping inbound() {
            return new FormMapping(254L, 2110, false,
                    "lxQKFNwLrb", "lxvyXPVcEC", "lxlataiqYe", "lxlFGbWqSc", "lxuSePtvnS", "lxeIwKtuLI",
                    "46499009", "88226806", "56381649", "64692827", "24715025", "11744746",
                    "入库资产清单", "lxQFeaUjOT", "52203017", true);
        }

        /**
         * 派发单映射（flowId=260，柳讯 2026-12-15 回告的 formJson）。
         * 表单无「生成卡片/按到货拆分」单选；明细表是派发明细表；申请人/部门/日期位于 layout_group 内提交时平铺。
         */
        static FormMapping dispatch() {
            return new FormMapping(260L, null, false,
                    "lxQKFNwLrb", "lxvyXPVcEC", "lxlataiqYe", "lxlFGbWqSc", "lxuSePtvnS", "lxBgSQezij",
                    "46499009", "88226806", "56381649", "64692827", "24715025", "68504277",
                    "派发明细表", "lxQFeaUjOT", "52203017", false);
        }

        /**
         * 退库单映射（flowId=261，柳讯 2026-12-17 回告的 formJson）。
         * 柳讯复用派发表模板，field/controlId 与 dispatch() 逐字一致；
         * 仅类别 options 为 RETURN、明细表首列标题为“退货单编号”（均非 field，不影响匹配）。
         */
        static FormMapping returnDoc() {
            return new FormMapping(261L, null, false,
                    "lxQKFNwLrb", "lxvyXPVcEC", "lxlataiqYe", "lxlFGbWqSc", "lxuSePtvnS", "lxBgSQezij",
                    "46499009", "88226806", "56381649", "64692827", "24715025", "68504277",
                    "退库明细表", "lxQFeaUjOT", "52203017", false);
        }

        /**
         * 维修单映射（flowId=262，柳讯 2026-12-17 回告的 formJson）。
         * 顶层字段与派发一致；明细表列较少（4 列，无领用人/使用部门），由 repairItem() 渲染。
         */
        static FormMapping repairDoc() {
            return new FormMapping(262L, null, false,
                    "lxQKFNwLrb", "lxvyXPVcEC", "lxlataiqYe", "lxlFGbWqSc", "lxuSePtvnS", "lxBgSQezij",
                    "46499009", "88226806", "56381649", "64692827", "24715025", "68504277",
                    "维修明细表", "lxQFeaUjOT", "52203017", false);
        }

        /**
         * 低值退库单映射（flowId=263，柳讯 2026-12-17 回告的 formJson）。
         * 顶层字段与派发一致；明细表 7 列（含资产数量），由 lowValueReturnItem() 渲染。
         */
        static FormMapping lowValueReturn() {
            return new FormMapping(263L, null, false,
                    "lxQKFNwLrb", "lxvyXPVcEC", "lxlataiqYe", "lxlFGbWqSc", "lxuSePtvnS", "lxBgSQezij",
                    "46499009", "88226806", "56381649", "64692827", "24715025", "68504277",
                    "低值退库明细表", "lxQFeaUjOT", "52203017", false);
        }

        static FormMapping mockOnly(long flowId, Integer flowVersionId) {
            return new FormMapping(flowId, flowVersionId, true,
                    "title", "category", "applicant", "dept", "applyDate", "items",
                    "t1", "t2", "t3", "t4", "t5", "t6",
                    "业务明细", "", "", false);
        }

        public long getFlowId() { return flowId; }
        public Integer getFlowVersionId() { return flowVersionId; }
        public boolean isMockOnly() { return mockOnly; }
    }
}
