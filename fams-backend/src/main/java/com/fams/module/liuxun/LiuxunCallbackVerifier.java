package com.fams.module.liuxun;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

/**
 * 柳讯「流程完成消息推送」签名校验（对接说明 4.4）。
 *
 * <p>鉴权头：{@code Authorization: token {timestamp};{serverName};{signature}}。
 * 签名 = Base64URLSafe_NoPadding(HMAC-SHA1(密钥, timestamp + serverName + path + method大写))，
 * 拼接无分隔符；时间戳毫秒级，允许 ±5 分钟偏差。</p>
 *
 * <p>验签逻辑做成纯静态方法便于单测；{@link #verify(String, String, String, String, long)}
 * 抛出异常表达失败原因，由调用方映射为 401/403 响应。</p>
 */
@Slf4j
@Component
public class LiuxunCallbackVerifier {

    /** 签名允许的时间偏差：±5 分钟（对接说明 4.3） */
    public static final long WINDOW_MS = 5L * 60 * 1000;

    /** 解析后的鉴权头 */
    public static class Token {
        private final String timestamp;
        private final String serverName;
        private final String signature;

        Token(String timestamp, String serverName, String signature) {
            this.timestamp = timestamp;
            this.serverName = serverName;
            this.signature = signature;
        }

        public String getTimestamp() { return timestamp; }
        public String getServerName() { return serverName; }
        public String getSignature() { return signature; }
    }

    /** 验签失败（区分缺头/格式错/过期/签名不符，便于返回可读 message） */
    public static class VerifyException extends Exception {
        public VerifyException(String message) {
            super(message);
        }
    }

    /** 解析 Authorization 头，必须恰好 3 段 */
    public static Token parse(String authorization) throws VerifyException {
        if (authorization == null || !authorization.toLowerCase().startsWith("token")) {
            throw new VerifyException("缺少 Authorization 或前缀不是 token");
        }
        String token = authorization.substring("token".length()).trim();
        String[] parts = token.split(";", -1);
        if (parts.length != 3) {
            throw new VerifyException("Authorization 段数不为 3");
        }
        return new Token(parts[0], parts[1], parts[2]);
    }

    /**
     * 完整验签：解析 + 时间戳窗口 + serverName 白名单 + 签名常量时间比较。
     *
     * @param authorization 原始 Authorization 头
     * @param method        HTTP 方法（大写）
     * @param path          请求路径（不含域名、端口、查询参数）
     * @param allowedServerName 允许的 serverName（如 assetsv）
     * @param secret        密钥（UTF-8）
     * @throws VerifyException 任一步失败
     */
    public static void verify(String authorization, String method, String path,
                              String allowedServerName, String secret) throws VerifyException {
        verify(authorization, method, path, allowedServerName, secret, System.currentTimeMillis());
    }

    /** 带注入时钟的重载，便于单测时间戳窗口 */
    public static void verify(String authorization, String method, String path,
                              String allowedServerName, String secret, long nowMs) throws VerifyException {
        Token token = parse(authorization);
        if (!token.getTimestamp().matches("\\d+")) {
            throw new VerifyException("时间戳不是纯数字");
        }
        long ts;
        try {
            ts = Long.parseLong(token.getTimestamp());
        } catch (NumberFormatException e) {
            throw new VerifyException("时间戳超出范围");
        }
        if (Math.abs(nowMs - ts) > WINDOW_MS) {
            throw new VerifyException("时间戳过期（偏差超过 5 分钟）");
        }
        if (allowedServerName == null || allowedServerName.isEmpty()
                || !allowedServerName.equals(token.getServerName())) {
            throw new VerifyException("serverName 不在允许列表");
        }
        if (secret == null || secret.isEmpty()) {
            throw new VerifyException("服务端未配置签名密钥");
        }
        String expected = sign(token.getTimestamp(), token.getServerName(), path, method, secret);
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                token.getSignature().getBytes(StandardCharsets.UTF_8))) {
            throw new VerifyException("签名校验失败");
        }
    }

    /** 计算签名：Base64URLSafe_NoPadding(HMAC-SHA1(key, timestamp+serverName+path+method)) */
    public static String sign(String timestamp, String serverName, String path, String method, String secret) {
        try {
            String data = timestamp + serverName + path + method.toUpperCase();
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("签名计算失败", e);
        }
    }
}
