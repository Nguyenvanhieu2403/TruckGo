package com.truckgo.payment.online;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** VNPay payment gateway 2.1.0: signed redirect, IPN/return verification and the merchant refund API. */
@Component
class VnPayGateway implements PaymentGateway {
    static final DateTimeFormatter VNP_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneId.of("Asia/Ho_Chi_Minh"));
    private final OnlinePaymentProperties properties;

    VnPayGateway(OnlinePaymentProperties properties) { this.properties = properties; }

    @Override public String code() { return "VNPAY"; }
    @Override public String label() { return "VNPay (thẻ ATM, Visa/Master, QR ngân hàng)"; }

    @Override
    public boolean enabled() {
        return properties.vnpay() && notBlank(properties.tmnCode()) && notBlank(properties.hashSecret()) && notBlank(properties.returnUrl());
    }

    @Override
    public String checkoutUrl(Checkout c) {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("vnp_Version", "2.1.0");
        p.put("vnp_Command", "pay");
        p.put("vnp_TmnCode", properties.tmnCode().trim());
        p.put("vnp_Amount", hundredths(c.amount()));
        p.put("vnp_CurrCode", "VND");
        p.put("vnp_TxnRef", c.txnRef());
        p.put("vnp_OrderInfo", c.orderInfo());
        p.put("vnp_OrderType", "other");
        p.put("vnp_Locale", "vn");
        p.put("vnp_ReturnUrl", properties.returnUrl().trim());
        p.put("vnp_IpAddr", c.clientIp() == null || c.clientIp().isBlank() ? "127.0.0.1" : c.clientIp());
        p.put("vnp_CreateDate", VNP_TIME.format(c.now()));
        p.put("vnp_ExpireDate", VNP_TIME.format(c.now().plus(properties.expireAfter())));
        return properties.payUrl() + "?" + VnPaySigner.query(p) + "&vnp_SecureHash=" + VnPaySigner.sign(properties.hashSecret(), p);
    }

    @Override
    public Callback verify(Map<String, String> params) {
        if (!enabled() || !VnPaySigner.verify(properties.hashSecret(), params)) return Callback.invalid();
        if (!properties.tmnCode().trim().equals(params.get("vnp_TmnCode"))) return Callback.invalid();
        BigDecimal amount;
        try { amount = new BigDecimal(params.getOrDefault("vnp_Amount", "")).movePointLeft(2); } catch (NumberFormatException ex) { return Callback.invalid(); }
        boolean success = "00".equals(params.get("vnp_ResponseCode")) && "00".equals(params.getOrDefault("vnp_TransactionStatus", "00"));
        return new Callback(true, params.get("vnp_TxnRef"), amount, success, params.get("vnp_TransactionNo"), params.get("vnp_ResponseCode"), params.get("vnp_BankCode"));
    }

    @Override
    public RefundResult refund(RefundRequest r) {
        Map<String, String> body = refundBody(r);
        Map<String, Object> answer = GatewayHttp.postJson(properties.apiUrl(), body);
        String code = GatewayHttp.str(answer, "vnp_ResponseCode");
        return new RefundResult("00".equals(code), GatewayHttp.str(answer, "vnp_TransactionNo"), code, GatewayHttp.str(answer, "vnp_Message"));
    }

    /** Fields and hash order follow VNPay's refund API (vnp_Command=refund); "02" full refund, "03" partial. */
    Map<String, String> refundBody(RefundRequest r) {
        Map<String, String> b = new LinkedHashMap<>();
        b.put("vnp_RequestId", UUID.randomUUID().toString().replace("-", ""));
        b.put("vnp_Version", "2.1.0");
        b.put("vnp_Command", "refund");
        b.put("vnp_TmnCode", properties.tmnCode().trim());
        b.put("vnp_TransactionType", r.full() ? "02" : "03");
        b.put("vnp_TxnRef", r.txn().getTxnRef());
        b.put("vnp_Amount", hundredths(r.amount()));
        b.put("vnp_TransactionNo", r.txn().getProviderTxnNo() == null ? "" : r.txn().getProviderTxnNo());
        b.put("vnp_TransactionDate", VNP_TIME.format(r.txn().getCreatedAt()));
        b.put("vnp_CreateBy", r.actor());
        b.put("vnp_CreateDate", VNP_TIME.format(r.now()));
        b.put("vnp_IpAddr", "127.0.0.1");
        b.put("vnp_OrderInfo", "Hoan tien " + r.txn().getTxnRef());
        String data = String.join("|", b.get("vnp_RequestId"), b.get("vnp_Version"), b.get("vnp_Command"), b.get("vnp_TmnCode"), b.get("vnp_TransactionType"),
                b.get("vnp_TxnRef"), b.get("vnp_Amount"), b.get("vnp_TransactionNo"), b.get("vnp_TransactionDate"), b.get("vnp_CreateBy"),
                b.get("vnp_CreateDate"), b.get("vnp_IpAddr"), b.get("vnp_OrderInfo"));
        b.put("vnp_SecureHash", Hmac.sha512(properties.hashSecret(), data));
        return b;
    }

    private static String hundredths(BigDecimal amount) { return amount.setScale(0, RoundingMode.HALF_UP).movePointRight(2).toBigInteger().toString(); }

    private static boolean notBlank(String v) { return v != null && !v.isBlank(); }
}
