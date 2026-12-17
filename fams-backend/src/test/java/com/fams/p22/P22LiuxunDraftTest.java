package com.fams.p22;

import com.fams.contract.EnumCatalog;
import com.fams.engine.GenericService;
import com.fams.module.liuxun.LiuxunApprovalSigner;
import com.fams.module.liuxun.LiuxunDraftClient;
import com.fams.module.liuxun.LiuxunDraftSubmissionService;
import com.fams.module.liuxun.LiuxunProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** P3-A：出站签名、规范载荷与 V2 入库单 formData 映射。 */
class P22LiuxunDraftTest {

    @Test
    void signerIsDeterministicUrlSafeWithoutPadding() {
        String a = LiuxunApprovalSigner.signature(1765152000000L, "assetsv",
                "/third-party/ASSET_KEY/draft/save", "POST", "unit-test-secret");
        String b = LiuxunApprovalSigner.signature(1765152000000L, "assetsv",
                "/third-party/ASSET_KEY/draft/save", "POST", "unit-test-secret");
        assertThat(a).isEqualTo(b);
        assertThat(a).matches("[A-Za-z0-9_-]+");
        assertThat(a).doesNotContain("=");
        assertThat(LiuxunApprovalSigner.authorization(1765152000000L, "assetsv",
                "/third-party/ASSET_KEY/draft/save", "POST", "unit-test-secret"))
                .startsWith("token 1765152000000;assetsv;");
    }

    @Test
    void inboundDraftRendersV2FieldsAndSavesDraftResult() {
        GenericService genericService = mock(GenericService.class);
        EnumCatalog enumCatalog = mock(EnumCatalog.class);
        LiuxunDraftClient draftClient = mock(LiuxunDraftClient.class);
        LiuxunProperties properties = new LiuxunProperties();
        properties.setMock(true);
        when(enumCatalog.label("ASSET_CATEGORY", "ELECTRONIC")).thenReturn("电子设备");
        when(genericService.get("org-users", "U1")).thenReturn(user());
        when(genericService.get("org-companies", "C1")).thenReturn(named("测试公司"));
        when(genericService.get("org-departments", "D1")).thenReturn(named("测试部门"));
        when(genericService.get("fixed-assets", "A1")).thenReturn(asset());
        when(draftClient.resolveUserId(any())).thenReturn(9137L);
        when(draftClient.saveDraft(anyLong(), anyLong(), any(), any()))
                .thenReturn(new LiuxunDraftClient.DraftResult("D1", "F1", "mock://draft/D1"));

        LiuxunDraftSubmissionService service = new LiuxunDraftSubmissionService(
                genericService, enumCatalog, properties, draftClient, new ObjectMapper());

        Map<String, Object> doc = new HashMap<>();
        doc.put("code", "RK-P3-A-001");
        doc.put("name", "P3-A 入库单");
        doc.put("companyId", "C1");
        doc.put("assetId", "A1");
        doc.put("creatorId", "U1");
        doc.put("status", "DRAFT");
        doc.put("remark", "P3-A 测试");

        LiuxunDraftClient.DraftResult result = service.createDraft(
                "fixed-asset-doc-lists-inbound", "INBOUND", doc);
        assertThat(result.getDraftId()).isEqualTo("D1");

        ArgumentCaptor<String> formData = ArgumentCaptor.forClass(String.class);
        org.mockito.Mockito.verify(draftClient).saveDraft(eq(9137L), eq(254L), eq(2110), formData.capture());
        assertThat(formData.getValue()).contains("lxQKFNwLrb");
        assertThat(formData.getValue()).contains("lxeIwKtuLI");
        assertThat(formData.getValue()).contains("GD-P3-A-001");
        assertThat(formData.getValue()).contains("电子设备");
    }

    @Test
    void dispatchRendersRealFormJsonFieldsAndUsesTargetDept() {
        GenericService genericService = mock(GenericService.class);
        EnumCatalog enumCatalog = mock(EnumCatalog.class);
        LiuxunDraftClient draftClient = mock(LiuxunDraftClient.class);
        LiuxunProperties properties = new LiuxunProperties();
        properties.setMock(true);
        Map<String, Object> receiver = user();
        receiver.put("name", "领用人");
        when(genericService.get("org-users", "U1")).thenReturn(user());
        when(genericService.get("org-users", "U2")).thenReturn(receiver);
        when(genericService.get("org-companies", "C1")).thenReturn(named("测试公司"));
        when(genericService.get("org-departments", "D1")).thenReturn(named("目标使用部门"));
        when(genericService.get("fixed-assets", "A1")).thenReturn(asset());
        when(draftClient.resolveUserId(any())).thenReturn(9137L);
        when(draftClient.saveDraft(anyLong(), anyLong(), any(), any()))
                .thenReturn(new LiuxunDraftClient.DraftResult("D2", "F2", "mock://draft/D2"));

        LiuxunDraftSubmissionService service = new LiuxunDraftSubmissionService(
                genericService, enumCatalog, properties, draftClient, new ObjectMapper());
        Map<String, Object> doc = new HashMap<>();
        doc.put("code", "FP-P3-A-001");
        doc.put("name", "P3-A 派发单");
        doc.put("companyId", "C1");
        doc.put("assetId", "A1");
        doc.put("creatorId", "U1");
        doc.put("receiverId", "U2");
        doc.put("deptId", "D1");
        doc.put("status", "DRAFT");

        assertThat(service.createDraft("fixed-asset-doc-lists-alloc", "DISPATCH", doc).getDraftId())
                .isEqualTo("D2");

        ArgumentCaptor<String> formData = ArgumentCaptor.forClass(String.class);
        // flowId=260、flowVersionId 不传（null）
        org.mockito.Mockito.verify(draftClient).saveDraft(eq(9137L), eq(260L), eq(null), formData.capture());
        String json = formData.getValue();
        // 派发表单真实控件：派发明细表，不含入库专属单选/入库清单表
        assertThat(json).contains("lxBgSQezij").contains("68504277");
        assertThat(json).doesNotContain("lxvgfvpSDi").doesNotContain("lxrilqCDwx")
                .doesNotContain("lxeIwKtuLI");
        // 明细列按 formJson field 写入
        assertThat(json).contains("lxCsDEyfyn").contains("lxxJxwRthe")
                .contains("lxDKhqKiIh").contains("lxkPMOWwTp")
                .contains("lxRJKtiwKH").contains("lxeQwOMjcT");
        // 使用部门为 business_org 组织数组，领用人手机号取领用人账号
        assertThat(json).contains("\"id\":\"D1\"").contains("目标使用部门");
        assertThat(json).contains("13015764128");
    }

    @Test
    void returnRendersFormJsonFieldsWithFlow261() {
        GenericService genericService = mock(GenericService.class);
        EnumCatalog enumCatalog = mock(EnumCatalog.class);
        LiuxunDraftClient draftClient = mock(LiuxunDraftClient.class);
        LiuxunProperties properties = new LiuxunProperties();
        properties.setMock(true);
        Map<String, Object> receiver = user();
        receiver.put("name", "退库经办人");
        when(genericService.get("org-users", "U1")).thenReturn(user());
        when(genericService.get("org-users", "U2")).thenReturn(receiver);
        when(genericService.get("org-companies", "C1")).thenReturn(named("测试公司"));
        when(genericService.get("org-departments", "D1")).thenReturn(named("目标使用部门"));
        when(genericService.get("fixed-assets", "A1")).thenReturn(asset());
        when(draftClient.resolveUserId(any())).thenReturn(9137L);
        when(draftClient.saveDraft(anyLong(), anyLong(), any(), any()))
                .thenReturn(new LiuxunDraftClient.DraftResult("D3", "F3", "mock://draft/D3"));

        LiuxunDraftSubmissionService service = new LiuxunDraftSubmissionService(
                genericService, enumCatalog, properties, draftClient, new ObjectMapper());
        Map<String, Object> doc = new HashMap<>();
        doc.put("code", "FP-P3-A-RET-001");
        doc.put("name", "P3-A 退库单");
        doc.put("companyId", "C1");
        doc.put("assetId", "A1");
        doc.put("creatorId", "U1");
        doc.put("receiverId", "U2");
        doc.put("deptId", "D1");
        doc.put("status", "DRAFT");

        assertThat(service.createDraft("fixed-asset-doc-lists-back", "RETURN", doc).getDraftId())
                .isEqualTo("D3");

        ArgumentCaptor<String> formData = ArgumentCaptor.forClass(String.class);
        // 退库 flowId=261、flowVersionId 不传（null）
        org.mockito.Mockito.verify(draftClient).saveDraft(eq(9137L), eq(261L), eq(null), formData.capture());
        String json = formData.getValue();
        // 退库复用派发表控件：明细表与列 field 全部落位，无入库专属单选
        assertThat(json).contains("lxBgSQezij").contains("68504277");
        assertThat(json).doesNotContain("lxvgfvpSDi").doesNotContain("lxrilqCDwx")
                .doesNotContain("lxeIwKtuLI");
        assertThat(json).contains("lxCsDEyfyn").contains("lxxJxwRthe")
                .contains("lxDKhqKiIh").contains("lxkPMOWwTp")
                .contains("lxRJKtiwKH").contains("lxeQwOMjcT");
        // 类别为 RETURN、使用部门为组织数组、经办人手机号来自账号
        assertThat(json).contains("\"value\":\"RETURN\"");
        assertThat(json).contains("\"id\":\"D1\"").contains("目标使用部门");
        assertThat(json).contains("13015764128");
    }

    @Test
    void repairRendersFormJsonFieldsWithFlow262() {
        GenericService genericService = mock(GenericService.class);
        EnumCatalog enumCatalog = mock(EnumCatalog.class);
        LiuxunDraftClient draftClient = mock(LiuxunDraftClient.class);
        LiuxunProperties properties = new LiuxunProperties();
        properties.setMock(true);
        when(genericService.get("org-users", "U1")).thenReturn(user());
        when(genericService.get("org-companies", "C1")).thenReturn(named("测试公司"));
        when(genericService.get("org-departments", "D1")).thenReturn(named("目标使用部门"));
        when(genericService.get("fixed-assets", "A1")).thenReturn(asset());
        when(draftClient.resolveUserId(any())).thenReturn(9137L);
        when(draftClient.saveDraft(anyLong(), anyLong(), any(), any()))
                .thenReturn(new LiuxunDraftClient.DraftResult("D4", "F4", "mock://draft/D4"));

        LiuxunDraftSubmissionService service = new LiuxunDraftSubmissionService(
                genericService, enumCatalog, properties, draftClient, new ObjectMapper());
        Map<String, Object> doc = new HashMap<>();
        doc.put("code", "FP-P3-A-REP-001");
        doc.put("name", "P3-A 维修单");
        doc.put("companyId", "C1");
        doc.put("assetId", "A1");
        doc.put("creatorId", "U1");
        doc.put("status", "DRAFT");

        assertThat(service.createDraft("fixed-asset-doc-lists-repair", "REPAIR", doc).getDraftId())
                .isEqualTo("D4");

        ArgumentCaptor<String> formData = ArgumentCaptor.forClass(String.class);
        // 维修 flowId=262、flowVersionId 不传（null）
        org.mockito.Mockito.verify(draftClient).saveDraft(eq(9137L), eq(262L), eq(null), formData.capture());
        String json = formData.getValue();
        // 明细表落位，无入库专属单选
        assertThat(json).contains("lxBgSQezij").contains("68504277");
        assertThat(json).doesNotContain("lxvgfvpSDi").doesNotContain("lxrilqCDwx")
                .doesNotContain("lxeIwKtuLI");
        // 维修表仅 4 列：单号/资产编码/资产名称/备注；不含手机号与使用部门列
        assertThat(json).contains("lxCsDEyfyn").contains("lxxJxwRthe")
                .contains("lxDKhqKiIh").contains("lxeQwOMjcT");
        assertThat(json).doesNotContain("lxkPMOWwTp").doesNotContain("lxRJKtiwKH");
        // 类别为 REPAIR
        assertThat(json).contains("\"value\":\"REPAIR\"");
    }

    @Test
    void flowIdAndVersionCanBeOverriddenBySystemParams() {
        GenericService genericService = mock(GenericService.class);
        EnumCatalog enumCatalog = mock(EnumCatalog.class);
        LiuxunDraftClient draftClient = mock(LiuxunDraftClient.class);
        LiuxunProperties properties = new LiuxunProperties();
        properties.setMock(true);
        when(genericService.get("org-users", "U1")).thenReturn(user());
        when(genericService.get("org-companies", "C1")).thenReturn(named("测试公司"));
        when(genericService.get("org-departments", "D1")).thenReturn(named("目标使用部门"));
        when(genericService.get("fixed-assets", "A1")).thenReturn(asset());
        // 系统参数覆盖 REPAIR 默认 flowId=262/version=null
        Map<String, Object> flowParam = new HashMap<>();
        flowParam.put("key", "sys.liuxun.flow.REPAIR");
        flowParam.put("value", "999");
        Map<String, Object> versionParam = new HashMap<>();
        versionParam.put("key", "sys.liuxun.version.REPAIR");
        versionParam.put("value", "7");
        java.util.List<Map<String, Object>> params = new java.util.ArrayList<>();
        params.add(flowParam);
        params.add(versionParam);
        when(genericService.list(any(), any())).thenReturn(params);
        when(draftClient.resolveUserId(any())).thenReturn(9137L);
        when(draftClient.saveDraft(anyLong(), anyLong(), any(), any()))
                .thenReturn(new LiuxunDraftClient.DraftResult("D5", "F5", "mock://draft/D5"));

        LiuxunDraftSubmissionService service = new LiuxunDraftSubmissionService(
                genericService, enumCatalog, properties, draftClient, new ObjectMapper());
        Map<String, Object> doc = new HashMap<>();
        doc.put("code", "FP-P3-A-REP-PARAM");
        doc.put("name", "参数覆盖测试");
        doc.put("companyId", "C1");
        doc.put("assetId", "A1");
        doc.put("creatorId", "U1");
        doc.put("status", "DRAFT");

        service.createDraft("fixed-asset-doc-lists-repair", "REPAIR", doc);

        // saveDraft 必须使用参数值 999/7，而非硬编码默认 262/null
        org.mockito.Mockito.verify(draftClient).saveDraft(eq(9137L), eq(999L), eq(7), any());
    }

    @Test
    void lowValueReturnRendersFormJsonFieldsWithFlow263() {
        GenericService genericService = mock(GenericService.class);
        EnumCatalog enumCatalog = mock(EnumCatalog.class);
        LiuxunDraftClient draftClient = mock(LiuxunDraftClient.class);
        LiuxunProperties properties = new LiuxunProperties();
        properties.setMock(true);
        when(genericService.get("org-users", "U1")).thenReturn(user());
        when(genericService.get("org-companies", "C1")).thenReturn(named("测试公司"));
        when(genericService.get("org-departments", "D1")).thenReturn(named("目标使用部门"));
        Map<String, Object> item = new HashMap<>();
        item.put("code", "WZ-P3-A-001");
        item.put("name", "低值物品");
        when(genericService.get("low-value-items", "I1")).thenReturn(item);
        when(draftClient.resolveUserId(any())).thenReturn(9137L);
        when(draftClient.saveDraft(anyLong(), anyLong(), any(), any()))
                .thenReturn(new LiuxunDraftClient.DraftResult("D6", "F6", "mock://draft/D6"));

        LiuxunDraftSubmissionService service = new LiuxunDraftSubmissionService(
                genericService, enumCatalog, properties, draftClient, new ObjectMapper());
        Map<String, Object> doc = new HashMap<>();
        doc.put("docNo", "LT-P3-A-001");
        doc.put("name", "P3-A 低值退库单");
        doc.put("companyId", "C1");
        doc.put("creatorId", "U1");
        doc.put("itemId", "I1");
        doc.put("itemName", "低值物品");
        doc.put("quantity", 3);
        doc.put("deptId", "D1");
        doc.put("status", "DRAFT");

        assertThat(service.createDraft("low-value-return", "LV_RETURN", doc).getDraftId())
                .isEqualTo("D6");

        ArgumentCaptor<String> formData = ArgumentCaptor.forClass(String.class);
        // 低值退库 flowId=263、flowVersionId 不传（null）
        org.mockito.Mockito.verify(draftClient).saveDraft(eq(9137L), eq(263L), eq(null), formData.capture());
        String json = formData.getValue();
        // 类别 LV_RETURN、明细 7 列含资产数量字段
        assertThat(json).contains("\"value\":\"LV_RETURN\"");
        assertThat(json).contains("lxBgSQezij").contains("68504277");
        assertThat(json).contains("lxCsDEyfyn").contains("lxxJxwRthe")
                .contains("lxDKhqKiIh").contains("lxdYcxEOCg")
                .contains("lxkPMOWwTp").contains("lxRJKtiwKH").contains("lxeQwOMjcT");
        // 物品编码来自 low-value-items、数量落位、使用部门为组织数组
        assertThat(json).contains("WZ-P3-A-001");
        assertThat(json).contains("\"id\":\"D1\"").contains("目标使用部门");
    }

    private static Map<String, Object> user() {
        Map<String, Object> user = new HashMap<>();
        user.put("username", "13015764128");
        user.put("phone", "13015764128");
        user.put("name", "测试用户");
        user.put("companyId", "C1");
        user.put("deptId", "D1");
        return user;
    }

    private static Map<String, Object> named(String name) {
        Map<String, Object> row = new HashMap<>();
        row.put("name", name);
        return row;
    }

    private static Map<String, Object> asset() {
        Map<String, Object> asset = new HashMap<>();
        asset.put("code", "GD-P3-A-001");
        asset.put("name", "测试笔记本");
        asset.put("category", "ELECTRONIC");
        asset.put("companyId", "C1");
        asset.put("deptId", "D1");
        asset.put("original", 6000D);
        asset.put("model", "T14");
        return asset;
    }
}
