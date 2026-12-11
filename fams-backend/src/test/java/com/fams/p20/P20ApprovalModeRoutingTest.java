package com.fams.p20;

import com.fams.TestAccounts;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fams.engine.GenericService;
import com.fams.security.LoginAttemptService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * P2 提交路由验收：按全局模式走 INTERNAL / LIUXUN / NONE 三分支。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class P20ApprovalModeRoutingTest {

    private static final String DOCS = "fixed-asset-doc-lists-inbound";
    private static final String ASSETS = "fixed-assets";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private GenericService genericService;
    @Autowired
    private LoginAttemptService loginAttemptService;

    private String token;

    @BeforeEach
    void login() throws Exception {
        loginAttemptService.loginSucceeded(TestAccounts.ADMIN);
        String response = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(credentials(TestAccounts.ADMIN, TestAccounts.PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        token = objectMapper.readTree(response).path("data").path("token").asText();
        assertThat(token).isNotBlank();
    }

    @AfterEach
    void restoreMode() {
        setParams(true, false);
    }

    @Test
    @DisplayName("INTERNAL：提交走现有 WF，固化 approvalSource=INTERNAL")
    void internalSubmitKeepsExistingFlow() throws Exception {
        setParams(true, false);
        String docId = pendingInboundDoc("P2-INTERNAL");

        JsonNode data = submit(docId);
        assertThat(data.path("status").asText()).isEqualTo("PROCESSING");
        Map<String, Object> saved = genericService.get(DOCS, docId);
        assertThat(text(saved.get("approvalSource"))).isEqualTo("INTERNAL");
        assertThat(text(saved.get("holdReason"))).isEmpty();
    }

    @Test
    @DisplayName("NONE：前置校验后直接完结并落账，写免审批轨迹")
    void noneSubmitCompletesDirectly() throws Exception {
        setParams(false, false);
        String docId = pendingInboundDoc("P2-NONE");
        String assetId = text(genericService.get(DOCS, docId).get("assetId"));

        JsonNode data = submit(docId);
        assertThat(data.path("status").asText()).isEqualTo("DONE");
        assertThat(data.path("message").asText()).contains("无需审批");
        Map<String, Object> saved = genericService.get(DOCS, docId);
        assertThat(text(saved.get("approvalSource"))).isEqualTo("NONE");
        assertThat(text(genericService.get(ASSETS, assetId).get("status"))).isEqualTo("IDLE");
    }

    @Test
    @DisplayName("LIUXUN：固化来源并锁定单据，本地审批动作返回 403")
    void liuxunSubmitLocksDocAndBlocksLocalApproval() throws Exception {
        setParams(false, true);
        String docId = pendingInboundDoc("P2-LIUXUN");

        JsonNode data = submit(docId);
        assertThat(data.path("status").asText()).isEqualTo("PROCESSING");
        assertThat(data.path("message").asText()).contains("柳讯");
        Map<String, Object> saved = genericService.get(DOCS, docId);
        assertThat(text(saved.get("approvalSource"))).isEqualTo("LIUXUN");
        assertThat(text(saved.get("holdReason"))).isEqualTo("DRAFT_READY");
        assertThat(text(saved.get("externalDraftId"))).startsWith("MOCK-DRAFT-");
        assertThat(data.path("pageUrl").asText()).startsWith("mock://liuxun/draft/");

        mockMvc.perform(auth(post("/api/approvals/action")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"docKey\":\"inbound\",\"docId\":\"" + docId + "\",\"action\":\"approve\"}")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("双开：柳讯优先，不生成本地审批")
    void bothOnUsesLiuxunPriority() throws Exception {
        setParams(true, true);
        String docId = pendingInboundDoc("P2-BOTH");

        submit(docId);
        assertThat(text(genericService.get(DOCS, docId).get("approvalSource"))).isEqualTo("LIUXUN");
    }

    private JsonNode submit(String docId) throws Exception {
        String body = mockMvc.perform(auth(post("/api/approvals/action")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"docKey\":\"inbound\",\"docId\":\"" + docId + "\",\"action\":\"submit\"}")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return objectMapper.readTree(body).path("data");
    }

    private String pendingInboundDoc(String prefix) throws Exception {
        Map<String, Object> asset = new HashMap<>();
        asset.put("code", prefix + "-ASSET-" + System.nanoTime());
        asset.put("name", "P2 测试资产");
        asset.put("category", "ELECTRONIC");
        asset.put("companyId", "C1");
        asset.put("deptId", "D1");
        asset.put("status", "PENDING_INBOUND");
        asset.put("original", 1000);
        asset.put("net", 1000);
        String assetId = text(genericService.create(ASSETS, asset).get("id"));

        Map<String, Object> doc = new HashMap<>();
        doc.put("code", prefix + "-" + System.nanoTime());
        doc.put("name", prefix + " 入库单");
        doc.put("companyId", "C1");
        doc.put("assetId", assetId);
        doc.put("creatorId", "U1");
        doc.put("status", "DRAFT");
        String body = mockMvc.perform(auth(post("/api/" + DOCS)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(doc))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return objectMapper.readTree(body).path("data").path("id").asText();
    }

    private void setParams(boolean internal, boolean liuxun) {
        for (Map<String, Object> row : genericService.list("system-params", new HashMap<>())) {
            String key = text(row.get("key"));
            if ("sys.approval.internal.enabled".equals(key)) {
                row.put("value", String.valueOf(internal));
                genericService.updateQuietly("system-params", text(row.get("id")), row);
            }
            if ("sys.approval.liuxun.enabled".equals(key)) {
                row.put("value", String.valueOf(liuxun));
                genericService.updateQuietly("system-params", text(row.get("id")), row);
            }
        }
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder builder) {
        return builder.header("Authorization", "Bearer " + token);
    }

    private static String credentials(String username, String password) throws Exception {
        Map<String, String> map = new HashMap<>();
        map.put("username", username);
        map.put("password", password);
        return new ObjectMapper().writeValueAsString(map);
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
