package com.fams.p21;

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
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * P21：柳讯流程完成消息推送 → 同步建卡落账（阶段二）。
 *
 * <p>验签纯函数 + MockMvc 端到端：覆盖签名、参数校验、建卡、幂等、响应资产编码。</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class P21LiuxunCallbackTest {

    private static final String PATH = "/api/liuxun/flow-callback";
    private static final String SERVER = "assetsv";
    private static final String SECRET = "test-approval-push-secret";
    private static final long NOW = 1_765_159_200_000L;

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private GenericService genericService;

    // ---------------------------------------------------------------- 验签纯函数

    @Test
    @DisplayName("HMAC-SHA1 签名与对接说明 4.4 算法一致")
    void signMatchesSpec() {
        String sign = LiuxunCallbackVerifier.sign("1765159200000", SERVER, PATH, "POST", SECRET);
        assertThat(sign).isNotBlank().doesNotContain("=").doesNotContain("+").doesNotContain("/");
        assertThat(LiuxunCallbackVerifier.sign("1765159200000", SERVER, PATH, "POST", SECRET)).isEqualTo(sign);
        assertThat(LiuxunCallbackVerifier.sign("1765159200000", SERVER, PATH, "post", SECRET)).isEqualTo(sign);
    }

    @Test
    @DisplayName("验签通过：合法 token")
    void verifyOk() throws Exception {
        String auth = auth(NOW, SERVER, PATH, SECRET);
        assertThatCode(() -> LiuxunCallbackVerifier.verify(auth, "POST", PATH, SERVER, SECRET, NOW))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("缺 token / 段数错 / 时间戳过期 / serverName 不符 / 签名错均被拒")
    void verifyFailures() {
        assertThatThrownBy(() -> LiuxunCallbackVerifier.verify(null, "POST", PATH, SERVER, SECRET, NOW))
                .isInstanceOf(LiuxunCallbackVerifier.VerifyException.class).hasMessageContaining("token");
        assertThatThrownBy(() -> LiuxunCallbackVerifier.verify("token 123;onlytwo", "POST", PATH, SERVER, SECRET, NOW))
                .isInstanceOf(LiuxunCallbackVerifier.VerifyException.class).hasMessageContaining("3");
        assertThatThrownBy(() -> LiuxunCallbackVerifier.verify(
                auth(NOW - LiuxunCallbackVerifier.WINDOW_MS - 1000, SERVER, PATH, SECRET),
                "POST", PATH, SERVER, SECRET, NOW))
                .isInstanceOf(LiuxunCallbackVerifier.VerifyException.class).hasMessageContaining("过期");
        assertThatThrownBy(() -> LiuxunCallbackVerifier.verify(auth(NOW, "other", PATH, SECRET),
                "POST", PATH, SERVER, SECRET, NOW))
                .isInstanceOf(LiuxunCallbackVerifier.VerifyException.class).hasMessageContaining("serverName");
        assertThatThrownBy(() -> LiuxunCallbackVerifier.verify(auth(NOW, SERVER, PATH, "wrong-secret"),
                "POST", PATH, SERVER, SECRET, NOW))
                .isInstanceOf(LiuxunCallbackVerifier.VerifyException.class).hasMessageContaining("签名");
    }

    // ---------------------------------------------------------------- MockMvc 端到端（阶段二：建卡落账）

    @Test
    @DisplayName("正常推送：HTTP 200 + 建卡 + 响应带资产编码 + 台账字段完整")
    void callbackOkAndLand() throws Exception {
        String flow = "FLC-P21-LAND-" + System.nanoTime();
        String body = "{\"flowSerialNumber\":\"" + flow + "\",\"docType\":\"INBOUND\",\"status\":5,"
                + "\"title\":\"入库审批\",\"applicant\":\"13800000002\","
                + "\"formData\":{\"assetName\":\"电脑\",\"assetCategory\":\"电子设备\",\"inboundQty\":\"1\","
                + "\"location\":\"2楼实验室\",\"brand\":\"联想\",\"specModel\":\"T14\"}}";
        String response = mockMvc.perform(post(PATH)
                        .header("Authorization", liveAuth(PATH))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.docCode").exists())
                .andExpect(jsonPath("$.data.items[0].assetCode").exists())
                .andReturn().getResponse().getContentAsString();
        JsonNode data = objectMapper.readTree(response).get("data");
        assertThat(data.get("flowId").asText()).isEqualTo(flow);
        assertThat(data.get("docCode").asText()).startsWith("RK");
        String assetCode = data.get("items").get(0).get("assetCode").asText();

        // 台账卡片：字段完整（系统字段名、不丢 location/brand/model）
        Map<String, String[]> q = new HashMap<>();
        q.put("code", new String[]{assetCode});
        List<Map<String, Object>> assets = genericService.list("fixed-assets", q);
        assertThat(assets).hasSize(1);
        Map<String, Object> asset = assets.get(0);
        assertThat(asset.get("name")).isEqualTo("电脑");
        assertThat(asset.get("category")).isEqualTo("ELECTRONIC");
        assertThat(asset.get("location")).isEqualTo("2楼实验室");
        assertThat(asset.get("brand")).isEqualTo("联想");
        assertThat(asset.get("model")).isEqualTo("T14");
        assertThat(asset.get("sourceTag")).isEqualTo("柳讯入库");
        // 购(建)时间兜底：未传 purchaseDate 时写入非空日期
        assertThat(String.valueOf(asset.getOrDefault("purchaseDate", ""))).isNotEmpty();
        assertThat(String.valueOf(asset.getOrDefault("inboundDate", ""))).isNotEmpty();
        // 未传 companyName 时，按申请人主职回填公司/部门（不再为空）
        assertThat(String.valueOf(asset.getOrDefault("companyId", ""))).isNotEmpty();
        assertThat(String.valueOf(asset.getOrDefault("deptId", ""))).isNotEmpty();

        // 入库单同样带公司归属
        String docCode = data.get("docCode").asText();
        Map<String, String[]> dq = new HashMap<>();
        dq.put("code", new String[]{docCode});
        List<Map<String, Object>> docs = genericService.list("fixed-asset-doc-lists-inbound", dq);
        assertThat(docs).hasSize(1);
        assertThat(String.valueOf(docs.get(0).getOrDefault("companyId", ""))).isNotEmpty();
    }

    @Test
    @DisplayName("申请人带 +86：规范化后带出公司/部门/审批人")
    void applicantWithCountryCodeNormalized() throws Exception {
        String flow = "FLC-P21-86APP-" + System.nanoTime();
        String body = "{\"flowSerialNumber\":\"" + flow + "\",\"docType\":\"INBOUND\",\"status\":5,"
                + "\"title\":\"带区号申请人\",\"applicant\":\"+8613800000002\","
                + "\"formData\":{\"assetName\":\"电脑\",\"assetCategory\":\"电子设备\",\"inboundQty\":\"1\","
                + "\"brand\":\"联想\",\"specModel\":\"T14\"}}";
        String response = mockMvc.perform(post(PATH)
                        .header("Authorization", liveAuth(PATH))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.items[0].assetCode").exists())
                .andReturn().getResponse().getContentAsString();
        String assetCode = objectMapper.readTree(response).get("data").get("items").get(0).get("assetCode").asText();

        Map<String, String[]> q = new HashMap<>();
        q.put("code", new String[]{assetCode});
        List<Map<String, Object>> assets = genericService.list("fixed-assets", q);
        assertThat(assets).hasSize(1);
        assertThat(String.valueOf(assets.get(0).getOrDefault("companyId", ""))).isNotEmpty();
        assertThat(String.valueOf(assets.get(0).getOrDefault("deptId", ""))).isNotEmpty();
        assertThat(String.valueOf(assets.get(0).getOrDefault("userId", ""))).isNotEmpty();

        Map<String, String[]> aq = new HashMap<>();
        aq.put("docId", new String[]{flow});
        List<Map<String, Object>> approvals = genericService.list("fixed-asset-doc-approvals", aq);
        assertThat(approvals).hasSize(1);
        assertThat(String.valueOf(approvals.get(0).getOrDefault("approverId", ""))).isNotEmpty();
    }

    @Test
    @DisplayName("缺申请人：仍建卡落账，审批记录写入且 approverId 留空（工作台可见）")
    void noApplicantStillTraced() throws Exception {
        String flow = "FLC-P21-NOAPP-" + System.nanoTime();
        String body = "{\"flowSerialNumber\":\"" + flow + "\",\"bizTypeCode\":\"INBOUND\",\"status\":5,"
                + "\"title\":\"无申请人测试\",\"applyDate\":\"2026-12-08\","
                + "\"formData\":[{\"assetName\":\"无主电脑\",\"assetCategory\":\"ELECTRONIC\",\"inboundQty\":\"1\"}]}";
        mockMvc.perform(post(PATH).header("Authorization", liveAuth(PATH))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        // 审批记录：无申请人也能写入（approverId 留空，不再用假 id）
        Map<String, String[]> q = new HashMap<>();
        q.put("docId", new String[]{flow});
        List<Map<String, Object>> approvals = genericService.list("fixed-asset-doc-approvals", q);
        assertThat(approvals).hasSize(1);
        assertThat(approvals.get(0).get("result")).isEqualTo("AGREE");
        assertThat(String.valueOf(approvals.get(0).getOrDefault("approverId", ""))).isEmpty();
    }

    @Test
    @DisplayName("柳讯新结构：顶层数组 + formData 多行明细，逐条建卡并返回编码")
    void arrayMultipleItems() throws Exception {
        String flow = "FLC-P21-MULTI-" + System.nanoTime();
        String body = "[{\"flowSerialNumber\":\"" + flow + "\",\"bizTypeCode\":\"INBOUND\",\"status\":5,"
                + "\"title\":\"t006\",\"formData\":["
                + "{\"assetName\":\"台式机\",\"assetCategory\":\"ELECTRONIC\",\"inboundQty\":\"2\"},"
                + "{\"assetName\":\"笔记本\",\"assetCategory\":\"电子设备\",\"inboundQty\":\"1\"}"
                + "]}]";
        String response = mockMvc.perform(post(PATH)
                        .header("Authorization", liveAuth(PATH))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn().getResponse().getContentAsString();
        JsonNode items = objectMapper.readTree(response).get("data").get("items");
        // 台式机 qty=2 默认拆分 → 2 张卡；笔记本 qty=1 → 1 张；共 3 张
        assertThat(items).hasSize(3);
        for (JsonNode item : items) {
            assertThat(item.get("assetCode").asText()).startsWith("GD");
        }
    }

    @Test
    @DisplayName("幂等：同一 flowSerialNumber 重复推送返回相同资产编码，不重复建卡")
    void idempotent() throws Exception {
        String flow = "FLC-P21-IDEMP-" + System.nanoTime();
        String body = "{\"flowSerialNumber\":\"" + flow + "\",\"docType\":\"INBOUND\",\"status\":5,"
                + "\"formData\":{\"assetName\":\"投影仪\",\"assetCategory\":\"电子设备\",\"inboundQty\":\"1\"}}";
        String first = mockMvc.perform(post(PATH).header("Authorization", liveAuth(PATH))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String second = mockMvc.perform(post(PATH).header("Authorization", liveAuth(PATH))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String code1 = objectMapper.readTree(first).get("data").get("items").get(0).get("assetCode").asText();
        String code2 = objectMapper.readTree(second).get("data").get("items").get(0).get("assetCode").asText();
        assertThat(code2).isEqualTo(code1);

        Map<String, String[]> q = new HashMap<>();
        q.put("code", new String[]{code1});
        assertThat(genericService.list("fixed-assets", q)).hasSize(1);
    }

    @Test
    @DisplayName("缺 flowSerialNumber / 缺 docType / 非法类别返回 400；签名错 401")
    void validationFailures() throws Exception {
        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post(PATH).header("Authorization", liveAuth(PATH))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":5}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("flowSerialNumber 不能为空"));

        mockMvc.perform(post(PATH).header("Authorization", liveAuth(PATH))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"flowSerialNumber\":\"FLC-P21-X-1\",\"status\":5}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("docType 不能为空"));

        mockMvc.perform(post(PATH).header("Authorization", liveAuth(PATH))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"flowSerialNumber\":\"FLC-P21-X-2\",\"docType\":\"INBOUND\",\"status\":5,"
                                + "\"formData\":{\"assetName\":\"电脑\",\"assetCategory\":\"资产/入库审批单\",\"inboundQty\":\"1\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("资产类别无效")));
    }

    // ---------------------------------------------------------------- helpers

    private String liveAuth(String path) {
        long ts = System.currentTimeMillis();
        String sig = LiuxunCallbackVerifier.sign(String.valueOf(ts), SERVER, path, "POST", SECRET);
        return "token " + ts + ";" + SERVER + ";" + sig;
    }

    private static String auth(long ts, String server, String path, String secret) {
        return "token " + ts + ";" + server + ";" + LiuxunCallbackVerifier.sign(
                String.valueOf(ts), server, path, "POST", secret);
    }
}
