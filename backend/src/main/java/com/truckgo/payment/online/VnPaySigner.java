package com.truckgo.payment.online;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.StringJoiner;
import java.util.TreeMap;

/**
 * VNPay 2.1.0 signing: parameters sorted by name, each "name=value" URL-encoded (US-ASCII, spaces as '+'), joined
 * with '&amp;', HMAC-SHA512 with the merchant hash secret, hex. vnp_SecureHash/vnp_SecureHashType are excluded.
 */
public final class VnPaySigner {
    private VnPaySigner() { }

    public static String query(Map<String, String> params) {
        StringJoiner out = new StringJoiner("&");
        new TreeMap<>(params).forEach((k, v) -> {
            if (v == null || v.isEmpty() || k.equals("vnp_SecureHash") || k.equals("vnp_SecureHashType")) return;
            out.add(URLEncoder.encode(k, StandardCharsets.US_ASCII) + "=" + URLEncoder.encode(v, StandardCharsets.US_ASCII));
        });
        return out.toString();
    }

    public static String sign(String secret, Map<String, String> params) {
        try {
            Mac mac = Mac.getInstance("HmacSHA512");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
            return HexFormat.of().formatHex(mac.doFinal(query(params).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }

    public static boolean verify(String secret, Map<String, String> params) {
        String given = params.get("vnp_SecureHash");
        if (given == null || secret == null) return false;
        String expected = sign(secret, params);
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII), given.toLowerCase(java.util.Locale.ROOT).getBytes(StandardCharsets.US_ASCII));
    }
}
