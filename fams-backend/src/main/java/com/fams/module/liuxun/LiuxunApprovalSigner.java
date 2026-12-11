package com.fams.module.liuxun;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * 柳讯审批第三方接口鉴权签名（V2 文档第 2 节）。
 *
 * <p>signText = timestamp + serverName + url + method，拼接无分隔符；
 * signature = Base64URLSafe_NoPadding(HMAC-SHA1(secret, signText))。</p>
 */
public final class LiuxunApprovalSigner {

    private static final String HMAC_SHA1 = "HmacSHA1";

    private LiuxunApprovalSigner() {
    }

    /** 生成 Authorization 头：token {timestamp};{serverName};{signature}。 */
    public static String authorization(long timestamp, String serverName, String url,
                                       String method, String secret) {
        return "token " + timestamp + ";" + serverName + ";" + signature(timestamp, serverName, url, method, secret);
    }

    /** 生成 URL-safe、无 padding 的签名值。 */
    public static String signature(long timestamp, String serverName, String url,
                                   String method, String secret) {
        String signText = timestamp + String.valueOf(serverName == null ? "" : serverName)
                + String.valueOf(url == null ? "" : url)
                + String.valueOf(method == null ? "" : method);
        try {
            Mac mac = Mac.getInstance(HMAC_SHA1);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_SHA1));
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(mac.doFinal(signText.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("柳讯签名生成失败", e);
        }
    }
}
