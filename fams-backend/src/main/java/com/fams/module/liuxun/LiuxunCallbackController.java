package com.fams.module.liuxun;

import com.fams.common.ApiException;
import com.fams.common.R;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 柳讯「流程完成消息推送」接收端点（对接说明 2026-12-08）。
 *
 * <p>路径 /api/liuxun/flow-callback，在 fams.security.permit-all 中放行：
 * 柳讯出站调用时没有本地 JWT，鉴权靠 HMAC-SHA1 签名（见 {@link LiuxunCallbackVerifier}）。</p>
 *
 * <p>阶段二：验签 → 参数校验 → 同步建卡落账（幂等/留痕/审批记录由 {@link LiuxunInboundLandingService} 处理）
 * → ack 带资产编码。5 秒内返回，建卡失败整体回滚。</p>
 */
@Slf4j
@RestController
@RequestMapping("/api/liuxun")
@RequiredArgsConstructor
public class LiuxunCallbackController {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final LiuxunProperties properties;
    private final LiuxunInboundLandingService landingService;

    /**
     * 流程完成推送：验签 + 幂等 + 留痕 + ack。必须在 5 秒内返回（对接说明 3.2）。
     */
    @PostMapping(value = "/flow-callback", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<R<Map<String, Object>>> flowCallback(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody(required = false) String rawBody,
            HttpServletRequest request) {
        // 0) 诊断日志：打印原始报文（Authorization 签名脱敏，密钥不记）。定位柳讯字段调整问题用。
        log.info("[liuxun-callback] 收到推送 contentType={} auth={} ip={} rawBody={}",
                request.getContentType(), maskAuthorization(authorization), clientIp(request),
                truncate(rawBody, 1200));

        // 1) 验签
        try {
            LiuxunCallbackVerifier.verify(authorization, "POST", request.getRequestURI(),
                    properties.getApprovalPushServerName(), properties.getApprovalPushSecret());
        } catch (LiuxunCallbackVerifier.VerifyException e) {
            log.warn("[liuxun-callback] 验签失败: {}", e.getMessage());
            return fail(HttpStatus.UNAUTHORIZED, 401, e.getMessage());
        }

        // 2) 解析 body（兼容对象/数组形态；非法 JSON 返回 400）
        Object parsed;
        try {
            parsed = rawBody == null || rawBody.trim().isEmpty()
                    ? null : MAPPER.readValue(rawBody, Object.class);
        } catch (Exception e) {
            log.warn("[liuxun-callback] JSON 解析失败: {}", e.getMessage());
            return fail(HttpStatus.BAD_REQUEST, 400, "请求体无法解析");
        }
        Map<String, Object> payload = asMap(parsed);
        String flowSerialNumber = text(payload.get("flowSerialNumber"));
        if (flowSerialNumber.isEmpty()) {
            return fail(HttpStatus.BAD_REQUEST, 400, "flowSerialNumber 不能为空");
        }

        // 3) 校验单子类型（兼容 docType / bizTypeCode，字符串）
        Object docType = payload.containsKey("docType") ? payload.get("docType") : payload.get("bizTypeCode");
        if (text(docType).isEmpty()) {
            return fail(HttpStatus.BAD_REQUEST, 400, "docType 不能为空");
        }

        // 4) 业务明细 + 建卡落账（同步，5 秒内）：幂等/留痕/审批记录由直落服务统一处理
        List<Map<String, Object>> lines = allItems(payload);
        String applicant = text(payload.get("applicant"));
        if (applicant.isEmpty()) {
            applicant = text(payload.get("initiator"));
        }
        try {
            LiuxunInboundLandingService.LandingResult landed =
                    landingService.land(flowSerialNumber, payload, lines, applicant);
            return ackLanded(flowSerialNumber, landed);
        } catch (ApiException e) {
            log.warn("[liuxun-callback] 落账失败: {} - {}", flowSerialNumber, e.getMessage());
            return fail(HttpStatus.valueOf(e.getCode() >= 400 && e.getCode() < 600 ? e.getCode() : 500),
                    e.getCode(), e.getMessage());
        } catch (RuntimeException e) {
            log.error("[liuxun-callback] 落账异常: {}", flowSerialNumber, e);
            return fail(HttpStatus.INTERNAL_SERVER_ERROR, 500, "入库落账失败：" + e.getMessage());
        }
    }

    /** 取业务明细全部行：新结构 items[] 数组 / 柳讯实际 formData 数组 / 旧 formData 对象 */
    private static List<Map<String, Object>> allItems(Map<String, Object> payload) {
        for (String key : new String[]{"items", "formData"}) {
            Object value = payload.get(key);
            if (value instanceof List) {
                List<Map<String, Object>> rows = new java.util.ArrayList<>();
                for (Object o : (List<?>) value) {
                    if (o instanceof Map) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> m = (Map<String, Object>) o;
                        rows.add(m);
                    }
                }
                return rows;
            }
            if (value instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> m = (Map<String, Object>) value;
                return Collections.singletonList(m);
            }
        }
        return Collections.emptyList();
    }

    /** 成功 ack：HTTP 200 + 信封 code=0 + data 带 docCode/items[].assetCode */
    private ResponseEntity<R<Map<String, Object>>> ackLanded(
            String flowSerialNumber, LiuxunInboundLandingService.LandingResult landed) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("messageId", "MSG-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16));
        data.put("receiveTime", LocalDateTime.now().format(TIME_FMT));
        data.put("flowId", flowSerialNumber);
        data.put("docCode", landed.getDocCode());
        data.put("items", landed.getItems());
        return ResponseEntity.ok(R.ok(data));
    }

    /** 失败响应：设置真实 HTTP 状态码 + JSON 信封 */
    private ResponseEntity<R<Map<String, Object>>> fail(HttpStatus status, int code, String message) {
        R<Map<String, Object>> body = new R<>();
        body.setCode(code);
        body.setMessage(message);
        body.setData(null);
        return ResponseEntity.status(status).body(body);
    }

    /** 请求体可能是对象或数组（对接说明 3.3 允许两种形态），取第一条对象 */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object body) {
        if (body instanceof Map) {
            return (Map<String, Object>) body;
        }
        if (body instanceof List) {
            List<?> list = (List<?>) body;
            if (!list.isEmpty() && list.get(0) instanceof Map) {
                return (Map<String, Object>) list.get(0);
            }
        }
        return Collections.emptyMap();
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    /** Authorization 脱敏：保留 token 前缀与 serverName，签名只留长度（密钥不进日志） */
    private static String maskAuthorization(String authorization) {
        if (authorization == null) {
            return "null";
        }
        String[] parts = authorization.trim().split(";", -1);
        if (parts.length == 3) {
            String prefix = parts[0].length() > 6 ? parts[0].substring(0, 6) + "…" : parts[0];
            return prefix + ";" + parts[1] + ";<sig:" + parts[2].length() + ">";
        }
        return "<malformed:" + authorization.length() + ">";
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "null";
        }
        return value.length() <= max ? value : value.substring(0, max) + "…(len=" + value.length() + ")";
    }

    private static String clientIp(HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");
        if (ip == null || ip.isEmpty()) {
            ip = request.getHeader("X-Real-IP");
        }
        if (ip == null || ip.isEmpty()) {
            ip = request.getRemoteAddr();
        }
        if (ip != null && ip.contains(",")) {
            ip = ip.split(",")[0].trim();
        }
        return ip == null ? "" : ip;
    }
}
