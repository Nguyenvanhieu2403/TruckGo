package com.truckgo.payment.online;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.truckgo.common.exception.BusinessRuleException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * ZaloPay v2: create an order (key1 MAC), verify the server callback (key2 MAC over "data") and the browser redirect
 * checksum (key2), and refund by zp_trans_id (looked up with /v2/query when only the redirect was seen).
 */
@Component
class ZaloPayGateway implements PaymentGateway {
    static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyMMdd").withZone(ZoneId.of("Asia/Ho_Chi_Minh"));
    private final OnlinePaymentProperties online;
    private final ZaloPayProperties properties;
    private final ObjectMapper json;

    ZaloPayGateway(OnlinePaymentProperties online, ZaloPayProperties properties, ObjectMapper json) {
        this.online = online;
        this.properties = properties;
        this.json = json;
    }

    @Override public String code() { return "ZALOPAY"; }
    @Override public String label() { return "Ví ZaloPay"; }
    @Override public boolean enabled() { return online.offers("zalopay") && properties.configured(); }
    @Override public int maxTxnRefLength() { return 40; }
    @Override public String txnRef(String base, Instant now) { return DAY.format(now) + "_" + base; }

    @Override
    public String checkoutUrl(Checkout c) {
        Map<String, Object> answer = GatewayHttp.postForm(properties.endpoint() + "/v2/create", createForm(c));
        if (!"1".equals(GatewayHttp.str(answer, "return_code")) || GatewayHttp.str(answer, "order_url") == null)
            throw new BusinessRuleException(HttpStatus.BAD_GATEWAY, "PAYMENT_GATEWAY_ERROR", "ZaloPay từ chối tạo giao dịch: " + GatewayHttp.str(answer, "return_message"));
        return GatewayHttp.str(answer, "order_url");
    }

    Map<String, String> createForm(Checkout c) {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("app_id", properties.appId());
        f.put("app_user", "truckgo");
        f.put("app_trans_id", c.txnRef());
        f.put("app_time", String.valueOf(c.now().toEpochMilli()));
        f.put("amount", whole(c.amount()));
        f.put("item", "[]");
        f.put("embed_data", "{\"redirecturl\":\"" + properties.returnUrl().replace("\"", "") + "\"}");
        f.put("description", "TruckGo - " + c.orderInfo());
        f.put("bank_code", "");
        f.put("callback_url", properties.callbackUrl());
        f.put("mac", Hmac.sha256(properties.key1(), String.join("|", f.get("app_id"), f.get("app_trans_id"), f.get("app_user"), f.get("amount"),
                f.get("app_time"), f.get("embed_data"), f.get("item"))));
        return f;
    }

    @Override
    public Callback verify(Map<String, String> p) {
        if (!enabled()) return Callback.invalid();
        if (p.containsKey("data") && p.containsKey("mac")) {
            if (!Hmac.same(Hmac.sha256(properties.key2(), p.get("data")), p.get("mac"))) return Callback.invalid();
            try {
                JsonNode d = json.readTree(p.get("data"));
                if (!properties.appId().equals(d.path("app_id").asText())) return Callback.invalid();
                // ZaloPay only calls back for successful payments.
                return new Callback(true, d.path("app_trans_id").asText(), new BigDecimal(d.path("amount").asText()), true,
                        d.path("zp_trans_id").asText(null), "1", d.path("channel").asText(null));
            } catch (Exception ex) {
                return Callback.invalid();
            }
        }
        String data = String.join("|", v(p, "appid"), v(p, "apptransid"), v(p, "pmcid"), v(p, "bankcode"), v(p, "amount"), v(p, "discountamount"), v(p, "status"));
        if (!Hmac.same(Hmac.sha256(properties.key2(), data), p.get("checksum")) || !properties.appId().equals(p.get("appid"))) return Callback.invalid();
        BigDecimal amount;
        try { amount = new BigDecimal(v(p, "amount")); } catch (NumberFormatException ex) { return Callback.invalid(); }
        return new Callback(true, p.get("apptransid"), amount, "1".equals(p.get("status")), null, p.get("status"), p.get("bankcode"));
    }

    @Override
    public RefundResult refund(RefundRequest r) {
        String zpTransId = r.txn().getProviderTxnNo() != null ? r.txn().getProviderTxnNo() : queryTransId(r.txn().getTxnRef());
        if (zpTransId == null) return new RefundResult(false, null, "NO_TRANS_ID", "Không tra được mã giao dịch ZaloPay");
        Map<String, Object> answer = GatewayHttp.postForm(properties.endpoint() + "/v2/refund", refundForm(r, zpTransId));
        String code = GatewayHttp.str(answer, "return_code");
        boolean accepted = "1".equals(code) || "3".equals(code);
        return new RefundResult(accepted, GatewayHttp.str(answer, "refund_id"), "1".equals(code) ? "SUCCESS" : "3".equals(code) ? "PROCESSING" : code,
                GatewayHttp.str(answer, "return_message"));
    }

    Map<String, String> refundForm(RefundRequest r, String zpTransId) {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("app_id", properties.appId());
        f.put("m_refund_id", DAY.format(r.now()) + "_" + properties.appId() + "_" + r.refundRef());
        f.put("zp_trans_id", zpTransId);
        f.put("amount", whole(r.amount()));
        f.put("timestamp", String.valueOf(r.now().toEpochMilli()));
        f.put("description", r.reason() == null || r.reason().isBlank() ? "TruckGo hoan tien" : r.reason());
        f.put("mac", Hmac.sha256(properties.key1(), String.join("|", f.get("app_id"), f.get("zp_trans_id"), f.get("amount"), f.get("description"), f.get("timestamp"))));
        return f;
    }

    private String queryTransId(String appTransId) {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("app_id", properties.appId());
        f.put("app_trans_id", appTransId);
        f.put("mac", Hmac.sha256(properties.key1(), properties.appId() + "|" + appTransId + "|" + properties.key1()));
        Map<String, Object> answer = GatewayHttp.postForm(properties.endpoint() + "/v2/query", f);
        return "1".equals(GatewayHttp.str(answer, "return_code")) ? GatewayHttp.str(answer, "zp_trans_id") : null;
    }

    private static String v(Map<String, String> p, String key) { String s = p.get(key); return s == null ? "" : s; }

    private static String whole(BigDecimal amount) { return amount.setScale(0, RoundingMode.HALF_UP).toBigInteger().toString(); }
}
