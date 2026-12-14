package com.fams.p23;

import com.fams.engine.GenericService;
import com.fams.module.liuxun.LiuxunCallbackVerifier;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * P23：柳讯回调分流——我方发起草稿方向只结算已有单据，不重复建卡。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class P23LiuxunCallbackSettlementTest {

    private static final String PATH = "/api/liuxun/flow-callback";
    private static final String SERVER = "assetsv";
    private static final String SECRET = "test-approval-push-secret";
    private static final String DOCS = "fixed-asset-doc-lists-inbound";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private GenericService genericService;

    @Test
    @DisplayName("出站草稿回调：按 externalFlowNo 命中 LIUXUN 单据，推进 DONE、结算已有资产、不建新卡")
    void outboundCallbackSettlesWithoutNewCard() throws Exception {
        String instanceCode = "ZC-P23-OUT-" + System.nanoTime();
        String docCode = "RKP23-" + System.nanoTime();
        String assetCode = "GDP23-" + System.nanoTime();

        String assetId = createAsset(assetCode);
        String docId = createOutboundDoc(docCode, assetId, instanceCode);

        long assetsBefore = countAssetsByCode(assetCode);
        String body = body(instanceCode, "INBOUND", assetCode, "https://liuxun.example/sheet?id=" + instanceCode);
        String response = push(body);

        JsonNode data = objectMapper.readTree(response).get("data");
        assertThat(data.get("flowId").asText()).isEqualTo(instanceCode);
        assertThat(data.get("docCode").asText()).isEqualTo(docCode);
        assertThat(data.get("items").get(0).get("assetCode").asText()).isEqualTo(assetCode);

        // 单据推进 DONE + 回写审批链接与终态
        Map<String, Object> doc = genericService.get(DOCS, docId);
        assertThat(text(doc.get("status"))).isEqualTo("DONE");
        assertThat(text(doc.get("externalApprovalUrl"))).contains("liuxun.example");
        assertThat(text(doc.get("externalStatus"))).isEqualTo("5");
        assertThat(text(doc.get("holdReason"))).isEmpty();

        // 已有资产 PENDING_INBOUND→IDLE，且未新建资产卡
        assertThat(text(genericService.get("fixed-assets", assetId).get("status"))).isEqualTo("IDLE");
        assertThat(countAssetsByCode(assetCode)).isEqualTo(assetsBefore);
    }

    @Test
    @DisplayName("幂等：同一 instanceCode 重复推送结果一致，不重复建卡")
    void repeatedPushIsIdempotent() throws Exception {
        String instanceCode = "ZC-P23-IDEM-" + System.nanoTime();
        String docCode = "RKP23I-" + System.nanoTime();
        String assetCode = "GDP23I-" + System.nanoTime();
        String assetId = createAsset(assetCode);
        createOutboundDoc(docCode, assetId, instanceCode);

        String body = body(instanceCode, "INBOUND", assetCode, "");
        JsonNode first = objectMapper.readTree(push(body)).get("data");
        long assetsAfterFirst = countAssetsByCode(assetCode);
        JsonNode second = objectMapper.readTree(push(body)).get("data");

        // messageId/receiveTime 是每次生成的响应信封，幂等口径看业务结果一致
        assertThat(second.get("flowId").asText()).isEqualTo(first.get("flowId").asText());
        assertThat(second.get("docCode").asText()).isEqualTo(first.get("docCode").asText());
        assertThat(second.get("items").toString()).isEqualTo(first.get("items").toString());
        assertThat(countAssetsByCode(assetCode)).isEqualTo(assetsAfterFirst);
    }

    @Test
    @DisplayName("localDocCode 兜底关联：无 externalFlowNo 命中时按本地单号找到出站单据")
    void fallBackToLocalDocCode() throws Exception {
        String instanceCode = "ZC-P23-LOCAL-" + System.nanoTime();
        String docCode = "RKP23L-" + System.nanoTime();
        String assetCode = "GDP23L-" + System.nanoTime();
        String assetId = createAsset(assetCode);

        // 造一张 externalFlowNo 与回调号不同、但 code=localDocCode 的 LIUXUN 单据
        Map<String, Object> doc = new HashMap<>();
        doc.put("code", docCode);
        doc.put("name", "P23 兜底入库单");
        doc.put("companyId", "C1");
        doc.put("assetId", assetId);
        doc.put("creatorId", "U1");
        doc.put("status", "PROCESSING");
        doc.put("approvalSource", "LIUXUN");
        doc.put("externalFlowNo", "ZC-OTHER-" + System.nanoTime());
        doc.put("holdReason", "DRAFT_READY");
        genericService.create(DOCS, doc);

        String body = "{\"flowSerialNumber\":\"" + instanceCode + "\",\"docType\":\"INBOUND\",\"status\":5,"
                + "\"localDocCode\":\"" + docCode + "\",\"redirect\":\"\","
                + "\"items\":[{\"assetCode\":\"" + assetCode + "\"}]}";
        JsonNode data = objectMapper.readTree(push(body)).get("data");
        assertThat(data.get("docCode").asText()).isEqualTo(docCode);
        assertThat(text(genericService.get("fixed-assets", assetId).get("status"))).isEqualTo("IDLE");
    }

    @Test
    @DisplayName("V2 字段：回调只带 instanceCode 也能命中出站单据结算（与 flowSerialNumber 兼容）")
    void instanceCodeFieldAlsoAccepted() throws Exception {
        String instanceCode = "ZC-P23-V2-" + System.nanoTime();
        String docCode = "RKP23V2-" + System.nanoTime();
        String assetCode = "GDP23V2-" + System.nanoTime();
        String assetId = createAsset(assetCode);
        createOutboundDoc(docCode, assetId, instanceCode);

        // 只带 instanceCode，不带 flowSerialNumber
        String body = "{\"instanceCode\":\"" + instanceCode + "\",\"docType\":\"INBOUND\",\"status\":5,"
                + "\"redirect\":\"\",\"items\":[{\"assetCode\":\"" + assetCode + "\"}]}";
        JsonNode data = objectMapper.readTree(push(body)).get("data");
        assertThat(data.get("flowId").asText()).isEqualTo(instanceCode);
        assertThat(data.get("docCode").asText()).isEqualTo(docCode);
        assertThat(text(genericService.get("fixed-assets", assetId).get("status"))).isEqualTo("IDLE");
    }

    @Test
    @DisplayName("事件分流：进度事件(NODE_ENTER)被忽略，单据仍 PROCESSING、资产不落账")
    void progressEventIgnored() throws Exception {
        String flow = "ZC-P23-PROG-" + System.nanoTime();
        String docCode = "RKP23PG-" + System.nanoTime();
        String assetCode = "GDP23PG-" + System.nanoTime();
        String assetId = createAsset(assetCode);
        String docId = createOutboundDoc(docCode, assetId, flow);

        String body = "{\"instanceCode\":\"" + flow + "\",\"docType\":\"INBOUND\",\"eventType\":\"NODE_ENTER\","
                + "\"eventSeq\":1,\"status\":2,\"items\":[{\"assetCode\":\"" + assetCode + "\"}]}";
        push(body);

        assertThat(text(genericService.get(DOCS, docId).get("status"))).isEqualTo("PROCESSING");
        assertThat(text(genericService.get("fixed-assets", assetId).get("status"))).isEqualTo("PENDING_INBOUND");
    }

    @Test
    @DisplayName("事件分流：撤回(FLOW_WITHDRAWN)保持 PROCESSING + holdReason=WITHDRAWN，资产仍占用")
    void withdrawnKeepsOccupied() throws Exception {
        String flow = "ZC-P23-WD-" + System.nanoTime();
        String docCode = "RKP23WD-" + System.nanoTime();
        String assetCode = "GDP23WD-" + System.nanoTime();
        String assetId = createAsset(assetCode);
        String docId = createOutboundDoc(docCode, assetId, flow);

        String body = "{\"instanceCode\":\"" + flow + "\",\"docType\":\"INBOUND\",\"eventType\":\"FLOW_WITHDRAWN\","
                + "\"eventSeq\":2,\"status\":7,\"items\":[{\"assetCode\":\"" + assetCode + "\"}]}";
        push(body);

        Map<String, Object> doc = genericService.get(DOCS, docId);
        assertThat(text(doc.get("status"))).isEqualTo("PROCESSING");
        assertThat(text(doc.get("holdReason"))).isEqualTo("WITHDRAWN");
        assertThat(text(genericService.get("fixed-assets", assetId).get("status"))).isEqualTo("PENDING_INBOUND");
    }

    @Test
    @DisplayName("事件分流：作废(FLOW_VOIDED)单据 REVOKED，业务回滚")
    void voidedRollsBack() throws Exception {
        String flow = "ZC-P23-VD-" + System.nanoTime();
        String docCode = "RKP23VD-" + System.nanoTime();
        String assetCode = "GDP23VD-" + System.nanoTime();
        String assetId = createAsset(assetCode);
        String docId = createOutboundDoc(docCode, assetId, flow);

        // 先办结结算
        push(body(flow, "INBOUND", assetCode, ""));
        assertThat(text(genericService.get("fixed-assets", assetId).get("status"))).isEqualTo("IDLE");

        // 再推作废
        String body = "{\"instanceCode\":\"" + flow + "\",\"docType\":\"INBOUND\",\"eventType\":\"FLOW_VOIDED\","
                + "\"eventSeq\":3,\"status\":8,\"items\":[{\"assetCode\":\"" + assetCode + "\"}]}";
        push(body);

        assertThat(text(genericService.get(DOCS, docId).get("status"))).isEqualTo("REVOKED");
        assertThat(text(genericService.get("fixed-assets", assetId).get("status"))).isEqualTo("PENDING_INBOUND");
    }

    @Test
    @DisplayName("事件分流：未知事件不识别时不落账、不建卡")
    void unknownEventIgnored() throws Exception {
        String flow = "ZC-P23-UNK-" + System.nanoTime();
        String docCode = "RKP23UNK-" + System.nanoTime();
        String assetCode = "GDP23UNK-" + System.nanoTime();
        String assetId = createAsset(assetCode);
        String docId = createOutboundDoc(docCode, assetId, flow);

        String body = "{\"instanceCode\":\"" + flow + "\",\"docType\":\"INBOUND\",\"eventType\":\"WHAT_EVER\","
                + "\"status\":999,\"items\":[{\"assetCode\":\"" + assetCode + "\"}]}";
        push(body);

        assertThat(text(genericService.get(DOCS, docId).get("status"))).isEqualTo("PROCESSING");
        assertThat(text(genericService.get("fixed-assets", assetId).get("status"))).isEqualTo("PENDING_INBOUND");
    }

    // ---------------------------------------------------------------- helpers

    private String createAsset(String code) {
        Map<String, Object> asset = new HashMap<>();
        asset.put("code", code);
        asset.put("name", "P23 结算资产");
        asset.put("category", "ELECTRONIC");
        asset.put("companyId", "C1");
        asset.put("deptId", "D1");
        asset.put("status", "PENDING_INBOUND");
        asset.put("original", 1000);
        asset.put("net", 1000);
        return text(genericService.create("fixed-assets", asset).get("id"));
    }

    private String createOutboundDoc(String docCode, String assetId, String instanceCode) {
        Map<String, Object> doc = new HashMap<>();
        doc.put("code", docCode);
        doc.put("name", "P23 出站入库单");
        doc.put("companyId", "C1");
        doc.put("assetId", assetId);
        doc.put("creatorId", "U1");
        doc.put("status", "PROCESSING");
        doc.put("approvalSource", "LIUXUN");
        doc.put("externalFlowNo", instanceCode);
        doc.put("externalStatus", "DRAFT_CREATED");
        doc.put("holdReason", "DRAFT_READY");
        return text(genericService.create(DOCS, doc).get("id"));
    }

    private String body(String instanceCode, String docType, String assetCode, String redirect) {
        return "{\"flowSerialNumber\":\"" + instanceCode + "\",\"docType\":\"" + docType + "\",\"status\":5,"
                + "\"redirect\":\"" + redirect + "\","
                + "\"items\":[{\"assetCode\":\"" + assetCode + "\"}]}";
    }

    private String push(String body) throws Exception {
        return mockMvc.perform(post(PATH).header("Authorization", liveAuth(PATH))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn().getResponse().getContentAsString();
    }

    private String liveAuth(String path) {
        long ts = System.currentTimeMillis();
        return "token " + ts + ";" + SERVER + ";" + LiuxunCallbackVerifier.sign(
                String.valueOf(ts), SERVER, path, "POST", SECRET);
    }

    private long countAssetsByCode(String code) {
        Map<String, String[]> q = new HashMap<>();
        q.put("code", new String[]{code});
        List<Map<String, Object>> rows = genericService.list("fixed-assets", q);
        return rows == null ? 0 : rows.size();
    }

    private static String text(Object v) {
        return v == null ? "" : String.valueOf(v).trim();
    }
}
