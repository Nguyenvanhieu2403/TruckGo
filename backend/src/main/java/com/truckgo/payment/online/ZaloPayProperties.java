package com.truckgo.payment.online;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * app.payment.zalopay: ZaloPay merchant credentials (sandbox: https://sb-openapi.zalopay.vn). key1 signs requests,
 * key2 verifies ZaloPay's callbacks and redirects. returnUrl is the web page ZaloPay redirects to
 * (/payment/zalopay-return); callbackUrl must be this backend's public {base}/api/v1/payments/zalopay/callback.
 */
@ConfigurationProperties("app.payment.zalopay")
public record ZaloPayProperties(String appId, String key1, String key2, String endpoint, String returnUrl, String callbackUrl) {
    public ZaloPayProperties {
        if (endpoint == null || endpoint.isBlank()) endpoint = "https://sb-openapi.zalopay.vn";
        endpoint = endpoint.replaceAll("/+$", "");
    }

    boolean configured() { return notBlank(appId) && notBlank(key1) && notBlank(key2) && notBlank(returnUrl) && notBlank(callbackUrl); }

    private static boolean notBlank(String v) { return v != null && !v.isBlank(); }
}
