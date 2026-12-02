package com.truckgo.payment.online;

import com.truckgo.common.exception.BusinessRuleException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * MoMo All-In-One v2: create a payment (captureWallet / payWithMethod), verify the IPN and the redirect (same signed
 * fields) and refund by transId. Signatures are HMAC-SHA256 over the documented "key=value&…" strings.
 */
@Component
class MomoGateway implements PaymentGateway {
    private final OnlinePaymentProperties online;
    private final MomoProperties properties;

    MomoGateway(OnlinePaymentProperties online, MomoProperties properties) {
        this.online = online;
        this.properties = properties;
    }

    @Override public String code() { return "MOMO"; }
    @Override public String label() { return "Ví MoMo"; }
    @Override public boolean enabled() { return online.offers("momo") && properties.configured(); }
    @Override public int maxTxnRefLength() { return 50; }

    @Override
    public String checkoutUrl(Checkout c) {
        Map<String, Object> body = createBody(c);
        Map<String, Object> answer = GatewayHttp.postJson(properties.endpoint() + "/v2/gateway/api/create", body);
        if (!"0".equals(GatewayHttp.str(answer, "resultCode")) || GatewayHttp.str(answer, "payUrl") == null)
            throw new BusinessRuleException(HttpStatus.BAD_GATEWAY, "PAYMENT_GATEWAY_ERROR", "MoMo từ chối tạo giao dịch: " + GatewayHttp.str(answer, "message"));
        return GatewayHttp.str(answer, "payUrl");
    }

    Map<String, Object> createBody(Checkout c) {
        String amount = whole(c.amount());
        String raw = "accessKey=" + properties.accessKey() + "&amount=" + amount + "&extraData=" + "&ipnUrl=" + properties.ipnUrl() + "&orderId=" + c.txnRef()
                + "&orderInfo=" + c.orderInfo() + "&partnerCode=" + properties.partnerCode() + "&redirectUrl=" + properties.returnUrl()
                + "&requestId=" + c.txnRef() + "&requestType=" + properties.requestType();
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("partnerCode", properties.partnerCode());
        b.put("requestId", c.txnRef());
        b.put("amount", Long.parseLong(amount));
        b.put("orderId", c.txnRef());
        b.put("orderInfo", c.orderInfo());
        b.put("redirectUrl", properties.returnUrl());
        b.put("ipnUrl", properties.ipnUrl());
        b.put("requestType", properties.requestType());
        b.put("extraData", "");
        b.put("lang", "vi");
        b.put("signature", Hmac.sha256(properties.secretKey(), raw));
        return b;
    }

    @Override
    public Callback verify(Map<String, String> p) {
        if (!enabled() || p.get("signature") == null || !properties.partnerCode().equals(p.get("partnerCode"))) return Callback.invalid();
        String raw = "accessKey=" + properties.accessKey() + "&amount=" + v(p, "amount") + "&extraData=" + v(p, "extraData") + "&message=" + v(p, "message")
                + "&orderId=" + v(p, "orderId") + "&orderInfo=" + v(p, "orderInfo") + "&orderType=" + v(p, "orderType") + "&partnerCode=" + v(p, "partnerCode")
                + "&payType=" + v(p, "payType") + "&requestId=" + v(p, "requestId") + "&responseTime=" + v(p, "responseTime") + "&resultCode=" + v(p, "resultCode")
                + "&transId=" + v(p, "transId");
        if (!Hmac.same(Hmac.sha256(properties.secretKey(), raw), p.get("signature"))) return Callback.invalid();
        BigDecimal amount;
        try { amount = new BigDecimal(v(p, "amount")); } catch (NumberFormatException ex) { return Callback.invalid(); }
        return new Callback(true, p.get("orderId"), amount, "0".equals(p.get("resultCode")), p.get("transId"), p.get("resultCode"), p.get("payType"));
    }

    @Override
    public RefundResult refund(RefundRequest r) {
        Map<String, Object> answer = GatewayHttp.postJson(properties.endpoint() + "/v2/gateway/api/refund", refundBody(r));
        String code = GatewayHttp.str(answer, "resultCode");
        return new RefundResult("0".equals(code), GatewayHttp.str(answer, "transId"), code, GatewayHttp.str(answer, "message"));
    }

    Map<String, Object> refundBody(RefundRequest r) {
        String amount = whole(r.amount());
        String description = r.reason() == null ? "" : r.reason();
        String raw = "accessKey=" + properties.accessKey() + "&amount=" + amount + "&description=" + description + "&orderId=" + r.refundRef()
                + "&partnerCode=" + properties.partnerCode() + "&requestId=" + r.refundRef() + "&transId=" + r.txn().getProviderTxnNo();
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("partnerCode", properties.partnerCode());
        b.put("orderId", r.refundRef());
        b.put("requestId", r.refundRef());
        b.put("amount", Long.parseLong(amount));
        b.put("transId", Long.parseLong(r.txn().getProviderTxnNo()));
        b.put("lang", "vi");
        b.put("description", description);
        b.put("signature", Hmac.sha256(properties.secretKey(), raw));
        return b;
    }

    private static String v(Map<String, String> p, String key) { String s = p.get(key); return s == null ? "" : s; }

    private static String whole(BigDecimal amount) { return amount.setScale(0, RoundingMode.HALF_UP).toBigInteger().toString(); }
}
