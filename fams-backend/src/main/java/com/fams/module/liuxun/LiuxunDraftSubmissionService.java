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
    private static final String COMPANIES = "org-companies";
    private static final String DEPARTMENTS = "org-departments";

    private final GenericService genericService;
    private final EnumCatalog enumCatalog;
    private final LiuxunProperties properties;
    private final LiuxunDraftClient draftClient;
    private final ObjectMapper objectMapper;

    /** P3-A 表单映射注册表。后续柳讯给 formJson 后，只需新增/替换映射。 */
    private final Map<String, FormMapping> mappings = new LinkedHashMap<String, FormMapping>() {{
        put("INBOUND", FormMapping.inbound());
        put("DISPATCH", FormMapping.mockOnly(999L, 1));
    }};

    /** 创建草稿，返回草稿 id / 流程预编码 / 页面链接。 */
    public LiuxunDraftClient.DraftResult createDraft(String collection, String bizType, Map<String, Object> doc) {
        FormMapping mapping = mappings.get(bizType);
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
        } else {
            payload.getItems().add(genericItem(docCode, asset, doc));
        }
        return payload;
    }

    /** 按 V2 formJson 渲染 formData；未知单据在 mock 下使用通用控件。 */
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

        if (!mapping.isMockOnly()) {
            controls.add(control("lxvgfvpSDi", "option_radio", "55317691",
                    "是否生成资产卡片", option("1", "是")));
            controls.add(control("lxrilqCDwx", "option_radio", "99631618",
                    "资产卡片是否按到货数量拆分", option("2", "否")));
            controls.add(control("lxQFeaUjOT", "text_multi_line", "52203017",
                    "说明", payload.getRemark()));
            controls.add(control("lxeIwKtuLI", "advanced_table", "11744746",
                    "入库资产清单", payload.getItems()));
        } else {
            controls.add(control(mapping.detailField, "advanced_table", mapping.detailControlId,
                    "业务明细", payload.getItems()));
        }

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

    /** 表单映射注册表项。V2 入库单字段固定；派发单真实映射待柳讯 formJson。 */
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

        private FormMapping(long flowId, Integer flowVersionId, boolean mockOnly,
                            String titleField, String categoryField, String applicantField,
                            String deptField, String dateField, String detailField,
                            String titleControlId, String categoryControlId, String applicantControlId,
                            String deptControlId, String dateControlId, String detailControlId) {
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
        }

        static FormMapping inbound() {
            return new FormMapping(254L, 2110, false,
                    "lxQKFNwLrb", "lxvyXPVcEC", "lxlataiqYe", "lxlFGbWqSc", "lxuSePtvnS", "lxeIwKtuLI",
                    "46499009", "88226806", "56381649", "64692827", "24715025", "11744746");
        }

        static FormMapping mockOnly(long flowId, Integer flowVersionId) {
            return new FormMapping(flowId, flowVersionId, true,
                    "title", "category", "applicant", "dept", "applyDate", "items",
                    "t1", "t2", "t3", "t4", "t5", "t6");
        }

        public long getFlowId() { return flowId; }
        public Integer getFlowVersionId() { return flowVersionId; }
        public boolean isMockOnly() { return mockOnly; }
    }
}
