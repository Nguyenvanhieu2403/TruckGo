package com.truckgo.payment.online;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * app.payment.momo: MoMo All-In-One (v2) credentials from the MoMo business portal (test environment:
 * https://test-payment.momo.vn). returnUrl is the web page MoMo sends the customer back to (/payment/momo-return);
 * ipnUrl must be this backend's public {base}/api/v1/payments/momo/ipn. requestType: captureWallet (MoMo app/QR) or
 * payWithMethod (lets the customer pick ATM/card too).
 */
@ConfigurationProperties("app.payment.momo")
public record MomoProperties(String partnerCode, String accessKey, String secretKey, String endpoint, String returnUrl, String ipnUrl, String requestType) {
    public MomoProperties {
        if (endpoint == null || endpoint.isBlank()) endpoint = "https://test-payment.momo.vn";
        if (requestType == null || requestType.isBlank()) requestType = "captureWallet";
        endpoint = endpoint.replaceAll("/+$", "");
    }

    boolean configured() { return notBlank(partnerCode) && notBlank(accessKey) && notBlank(secretKey) && notBlank(returnUrl) && notBlank(ipnUrl); }

    private static boolean notBlank(String v) { return v != null && !v.isBlank(); }
}
