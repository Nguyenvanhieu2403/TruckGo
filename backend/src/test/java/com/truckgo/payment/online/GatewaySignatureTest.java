package com.truckgo.payment.online;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GatewaySignatureTest {
    private final Instant now = Instant.parse("2026-12-01T03:04:05Z");
    private final OnlinePaymentProperties online = new OnlinePaymentProperties("vnpay, momo,zalopay", "TMN1", "VNSECRET", null, "https://app/ret", Duration.ofMinutes(15), null);
    private final MomoProperties momoProps = new MomoProperties("MOMO1", "ACCESS", "MOMOSECRET", null, "https://app/momo", "https://api/momo/ipn", null);
    private final ZaloPayProperties zaloProps = new ZaloPayProperties("2553", "KEY1", "KEY2", null, "https://app/zalo", "https://api/zalo/cb");

    @Test void hmacMatchesKnownVector() {
        // RFC 4231 test case 2.
        assertThat(Hmac.sha256("Jefe", "what do ya want for nothing?")).isEqualTo("5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843");
        assertThat(Hmac.same("ABCDEF", "abcdef")).isTrue();
    }

    @Test void providerListIsParsed() {
        assertThat(online.offers("momo")).isTrue();
        assertThat(online.offers("zalopay")).isTrue();
        assertThat(online.vnpay()).isTrue();
        assertThat(new OnlinePaymentProperties("none", null, null, null, null, null, null).offers("vnpay")).isFalse();
    }

    @Test void momoIpnSignatureVerifies() {
        MomoGateway momo = new MomoGateway(online, momoProps);
        Map<String, String> p = new HashMap<>(Map.of("partnerCode", "MOMO1", "orderId", "TG1", "requestId", "TG1", "amount", "350000", "orderInfo", "Thanh toan don TG1",
                "orderType", "momo_wallet", "transId", "4088878653", "resultCode", "0", "message", "Successful.", "payType", "qr"));
        p.put("responseTime", "1721720663942");
        p.put("extraData", "");
        String raw = "accessKey=ACCESS&amount=350000&extraData=&message=Successful.&orderId=TG1&orderInfo=Thanh toan don TG1&orderType=momo_wallet"
                + "&partnerCode=MOMO1&payType=qr&requestId=TG1&responseTime=1721720663942&resultCode=0&transId=4088878653";
        p.put("signature", Hmac.sha256("MOMOSECRET", raw));
        PaymentGateway.Callback cb = momo.verify(p);
        assertThat(cb.valid()).isTrue();
        assertThat(cb.success()).isTrue();
        assertThat(cb.amount()).isEqualByComparingTo("350000");
        assertThat(cb.providerTxnNo()).isEqualTo("4088878653");
        p.put("amount", "1");
        assertThat(momo.verify(p).valid()).isFalse();
    }

    @Test void momoCreateBodyIsSigned() {
        MomoGateway momo = new MomoGateway(online, momoProps);
        Map<String, Object> body = momo.createBody(new PaymentGateway.Checkout("TG1", new BigDecimal("350000"), "Thanh toan don TG1", "1.2.3.4", now));
        String raw = "accessKey=ACCESS&amount=350000&extraData=&ipnUrl=https://api/momo/ipn&orderId=TG1&orderInfo=Thanh toan don TG1&partnerCode=MOMO1"
                + "&redirectUrl=https://app/momo&requestId=TG1&requestType=captureWallet";
        assertThat(body.get("signature")).isEqualTo(Hmac.sha256("MOMOSECRET", raw));
        assertThat(body.get("amount")).isEqualTo(350000L);
    }

    @Test void zaloPayCallbackAndRedirectVerify() {
        ZaloPayGateway zalo = new ZaloPayGateway(online, zaloProps, new ObjectMapper());
        String data = "{\"app_id\":2553,\"app_trans_id\":\"261201_TG1\",\"amount\":350000,\"zp_trans_id\":240101000000123,\"channel\":38}";
        PaymentGateway.Callback cb = zalo.verify(Map.of("data", data, "mac", Hmac.sha256("KEY2", data), "type", "1"));
        assertThat(cb.valid()).isTrue();
        assertThat(cb.txnRef()).isEqualTo("261201_TG1");
        assertThat(cb.providerTxnNo()).isEqualTo("240101000000123");
        assertThat(zalo.verify(Map.of("data", data, "mac", "bad")).valid()).isFalse();

        Map<String, String> redirect = new HashMap<>(Map.of("appid", "2553", "apptransid", "261201_TG1", "pmcid", "38", "bankcode", "", "amount", "350000",
                "discountamount", "0", "status", "1"));
        redirect.put("checksum", Hmac.sha256("KEY2", "2553|261201_TG1|38||350000|0|1"));
        PaymentGateway.Callback back = zalo.verify(redirect);
        assertThat(back.valid()).isTrue();
        assertThat(back.success()).isTrue();
        assertThat(zalo.txnRef("TG1", now)).isEqualTo("261201_TG1");
    }

    @Test void zaloPayCreateMacFollowsDocumentedOrder() {
        ZaloPayGateway zalo = new ZaloPayGateway(online, zaloProps, new ObjectMapper());
        Map<String, String> f = zalo.createForm(new PaymentGateway.Checkout("261201_TG1", new BigDecimal("350000"), "Thanh toan don TG1", null, now));
        String expected = Hmac.sha256("KEY1", "2553|261201_TG1|truckgo|350000|" + now.toEpochMilli() + "|{\"redirecturl\":\"https://app/zalo\"}|[]");
        assertThat(f.get("mac")).isEqualTo(expected);
    }

    @Test void vnpayRefundHashCoversDocumentedFields() {
        VnPayGateway vnpay = new VnPayGateway(online);
        PaymentTransaction txn = new PaymentTransaction(java.util.UUID.randomUUID(), "VNPAY", "TG1123", new BigDecimal("350000"), now);
        txn.complete(true, "14000001", "00", "NCB", now);
        Map<String, String> b = vnpay.refundBody(new PaymentGateway.RefundRequest(txn, new BigDecimal("100000"), false, "khach huy", "RF1", "admin", now));
        assertThat(b.get("vnp_TransactionType")).isEqualTo("03");
        assertThat(b.get("vnp_Amount")).isEqualTo("10000000");
        String data = String.join("|", b.get("vnp_RequestId"), "2.1.0", "refund", "TMN1", "03", "TG1123", "10000000", "14000001", "20261201100405", "admin",
                "20261201100405", "127.0.0.1", "Hoan tien TG1123");
        assertThat(b.get("vnp_SecureHash")).isEqualTo(Hmac.sha512("VNSECRET", data));
    }
}
