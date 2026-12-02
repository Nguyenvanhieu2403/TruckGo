package com.truckgo.payment.online;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * app.payment.online: provider "none" (default: no online payment button) or "vnpay".
 * <ul>
 *   <li>tmnCode / hashSecret: from the VNPay merchant portal (sandbox credentials work against payUrl's sandbox);</li>
 *   <li>payUrl: https://sandbox.vnpayment.vn/paymentv2/vpcpay.html (sandbox) or the production URL VNPay gives you;</li>
 *   <li>returnUrl: the web app page the customer comes back to, e.g. https://truckgo.vn/payment/vnpay-return;</li>
 *   <li>the IPN URL to register with VNPay is {backend}/api/v1/payments/vnpay/ipn.</li>
 * </ul>
 */
@ConfigurationProperties("app.payment.online")
public record OnlinePaymentProperties(String provider, String tmnCode, String hashSecret, String payUrl, String returnUrl, Duration expireAfter) {
    public OnlinePaymentProperties {
        if (provider == null || provider.isBlank()) provider = "none";
        if (payUrl == null || payUrl.isBlank()) payUrl = "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html";
        if (expireAfter == null) expireAfter = Duration.ofMinutes(15);
    }

    public boolean vnpay() { return "vnpay".equalsIgnoreCase(provider.trim()); }
}
