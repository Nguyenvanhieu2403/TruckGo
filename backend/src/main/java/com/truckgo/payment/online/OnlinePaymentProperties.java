package com.truckgo.payment.online;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * app.payment.online: provider "none" (default: no online payment button), or a comma-separated list of the
 * gateways to offer: "vnpay", "momo", "zalopay" (each needs its own credentials; MoMo/ZaloPay are under app.payment.momo
 * and app.payment.zalopay). The fields below are VNPay's; apiUrl is VNPay's merchant API used for refunds.
 * <ul>
 *   <li>tmnCode / hashSecret: from the VNPay merchant portal (sandbox credentials work against payUrl's sandbox);</li>
 *   <li>payUrl: https://sandbox.vnpayment.vn/paymentv2/vpcpay.html (sandbox) or the production URL VNPay gives you;</li>
 *   <li>returnUrl: the web app page the customer comes back to, e.g. https://truckgo.vn/payment/vnpay-return;</li>
 *   <li>the IPN URL to register with VNPay is {backend}/api/v1/payments/vnpay/ipn.</li>
 * </ul>
 */
@ConfigurationProperties("app.payment.online")
public record OnlinePaymentProperties(String provider, String tmnCode, String hashSecret, String payUrl, String returnUrl, Duration expireAfter, String apiUrl) {
    public OnlinePaymentProperties {
        if (provider == null || provider.isBlank()) provider = "none";
        if (payUrl == null || payUrl.isBlank()) payUrl = "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html";
        if (expireAfter == null) expireAfter = Duration.ofMinutes(15);
        if (apiUrl == null || apiUrl.isBlank()) apiUrl = "https://sandbox.vnpayment.vn/merchant_webapi/api/transaction";
    }

    public boolean vnpay() { return offers("vnpay"); }

    public boolean offers(String gateway) {
        for (String p : provider.split(",")) if (p.trim().equalsIgnoreCase(gateway)) return true;
        return false;
    }
}
