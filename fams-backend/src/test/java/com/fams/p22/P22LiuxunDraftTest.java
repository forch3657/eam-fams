package com.fams.p22;

import com.fams.common.ApiException;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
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
    void dispatchUsesMockFormInMockModeButRequiresFormJsonInRealMode() {
        GenericService genericService = mock(GenericService.class);
        EnumCatalog enumCatalog = mock(EnumCatalog.class);
        LiuxunDraftClient draftClient = mock(LiuxunDraftClient.class);
        LiuxunProperties properties = new LiuxunProperties();
        properties.setMock(true);
        when(genericService.get("org-users", "U1")).thenReturn(user());
        when(genericService.get("org-companies", "C1")).thenReturn(named("测试公司"));
        when(genericService.get("org-departments", "D1")).thenReturn(named("测试部门"));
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

        properties.setMock(false);
        ApiException ex = assertThrows(ApiException.class,
                () -> service.createDraft("fixed-asset-doc-lists-alloc", "DISPATCH", doc));
        assertThat(ex.getMessage()).contains("formJson");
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
