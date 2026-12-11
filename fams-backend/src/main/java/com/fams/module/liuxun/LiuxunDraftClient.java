package com.fams.module.liuxun;

import com.fams.common.ApiException;
import com.fams.common.ErrorCode;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 柳讯审批草稿接口出站客户端（V2：user/by-phone + draft/save）。
 *
 * <p>mock=true 时不出站，返回可识别的伪结果，便于本地与 E2E 跑通链路；
 * 真实模式使用 HMAC-SHA1 签名，密钥只从配置/环境变量读取，不写日志。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LiuxunDraftClient {

    private final LiuxunProperties properties;
    private final ObjectMapper objectMapper;

    /** 手机号换柳讯 userId。 */
    public long resolveUserId(String phone) {
        if (phone == null || phone.trim().isEmpty()) {
            throw new ApiException(ErrorCode.BAD_REQUEST, "缺少发起人手机号，无法创建柳讯草稿");
        }
        if (properties.isMock()) {
            return properties.getMockUserId();
        }
        String path = thirdPartyPath("/user/by-phone");
        JsonNode result = call(HttpMethod.GET, path,
                UriComponentsBuilder.newInstance().queryParam("phone", phone.trim()).build().getQueryParams(),
                null);
        long userId = result.path("id").asLong(0L);
        if (userId <= 0) {
            throw new ApiException(ErrorCode.BAD_REQUEST,
                    "柳讯未返回有效 userId，手机号：" + maskPhone(phone));
        }
        return userId;
    }

    /** 保存柳讯草稿并返回链接。 */
    public DraftResult saveDraft(long userId, long flowId, Integer flowVersionId, String formData) {
        if (properties.isMock()) {
            String draftId = "MOCK-DRAFT-" + System.nanoTime();
            String instanceCode = "MOCK-FLOW-" + System.nanoTime();
            return new DraftResult(draftId, instanceCode, "mock://liuxun/draft/" + draftId);
        }
        if (userId <= 0 || flowId <= 0) {
            throw new ApiException(ErrorCode.BAD_REQUEST, "柳讯草稿缺少 userId 或 flowId");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("userId", userId);
        body.put("flowId", flowId);
        if (flowVersionId != null && flowVersionId > 0) {
            body.put("flowVersionId", flowVersionId);
        }
        body.put("formData", formData);

        String path = thirdPartyPath("/draft/save");
        JsonNode result = call(HttpMethod.POST, path, null, body);
        String draftId = text(result.get("draftId"));
        String instanceCode = text(result.get("instanceCode"));
        String pageUrl = text(result.get("pageUrl"));
        if (draftId.isEmpty()) {
            throw new ApiException(ErrorCode.SERVER, "柳讯草稿创建成功但未返回 draftId");
        }
        log.info("[liuxun-draft] 草稿已创建 draftId={} instanceCode={}", draftId, instanceCode);
        return new DraftResult(draftId, instanceCode, pageUrl);
    }

    /** 草稿创建结果。 */
    public static class DraftResult {
        private final String draftId;
        private final String instanceCode;
        private final String pageUrl;

        public DraftResult(String draftId, String instanceCode, String pageUrl) {
            this.draftId = draftId;
            this.instanceCode = instanceCode;
            this.pageUrl = pageUrl;
        }

        public String getDraftId() { return draftId; }
        public String getInstanceCode() { return instanceCode; }
        public String getPageUrl() { return pageUrl; }
    }

    private String thirdPartyPath(String suffix) {
        String authCode = StringUtils.hasText(properties.getApprovalAuthCode())
                ? properties.getApprovalAuthCode() : "ASSET_KEY";
        return "/third-party/" + authCode + suffix;
    }

    private JsonNode call(HttpMethod method, String path,
                          org.springframework.util.MultiValueMap<String, String> query,
                          Map<String, Object> body) {
        String base = StringUtils.hasText(properties.getApprovalDraftBaseUrl())
                ? properties.getApprovalDraftBaseUrl() : properties.getBaseUrl();
        if (!StringUtils.hasText(base)) {
            throw new ApiException(ErrorCode.BAD_REQUEST, "柳讯审批接口地址未配置");
        }
        String secret = properties.getApprovalPushSecret();
        if (!StringUtils.hasText(secret)) {
            throw new ApiException(ErrorCode.BAD_REQUEST, "柳讯审批签名密钥未配置");
        }

        UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(base + path);
        if (query != null) {
            builder.queryParams(query);
        }
        long timestamp = System.currentTimeMillis();
        String serverName = StringUtils.hasText(properties.getApprovalPushServerName())
                ? properties.getApprovalPushServerName() : "assetsv";
        String authorization = LiuxunApprovalSigner.authorization(
                timestamp, serverName, path, method.name(), secret);

        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, authorization);
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(java.util.Collections.singletonList(MediaType.APPLICATION_JSON));

        try {
            ResponseEntity<String> response = restTemplate().exchange(
                    builder.build().toUri(), method, new HttpEntity<>(body, headers), String.class);
            JsonNode root = objectMapper.readTree(response.getBody());
            if (!success(root.path("code"))) {
                throw new ApiException(ErrorCode.SERVER,
                        "柳讯接口失败：" + root.path("message").asText("未知错误"));
            }
            JsonNode result = root.get("result");
            return result == null ? objectMapper.createObjectNode() : result;
        } catch (ApiException e) {
            throw e;
        } catch (RestClientException e) {
            throw new ApiException(ErrorCode.SERVER, "柳讯接口网络失败：" + e.getMessage());
        } catch (Exception e) {
            throw new ApiException(ErrorCode.SERVER, "柳讯接口响应解析失败：" + e.getMessage());
        }
    }

    private RestTemplate restTemplate() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.getConnectTimeout());
        factory.setReadTimeout(properties.getReadTimeout());
        return new RestTemplate(factory);
    }

    private static boolean success(JsonNode code) {
        if (code == null || code.isNull()) {
            return false;
        }
        if (code.isNumber()) {
            return code.asInt() == 0;
        }
        String text = code.asText("").trim();
        return text.equals("0") || text.equals("0000000") || text.equals("000000");
    }

    private static String text(JsonNode node) {
        return node == null || node.isNull() ? "" : node.asText("").trim();
    }

    private static String maskPhone(String phone) {
        String digits = phone.replaceAll("[^0-9]", "");
        if (digits.length() <= 7) {
            return "***";
        }
        return digits.substring(0, 3) + "****" + digits.substring(digits.length() - 4);
    }
}
