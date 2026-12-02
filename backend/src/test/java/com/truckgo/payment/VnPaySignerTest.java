package com.truckgo.payment;

import com.truckgo.payment.online.VnPaySigner;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class VnPaySignerTest {
    @Test void queryIsSortedEncodedAndSkipsEmptyAndHashFields() {
        Map<String, String> p = new HashMap<>(Map.of("vnp_TxnRef", "TG1", "vnp_Amount", "1000000", "vnp_OrderInfo", "Thanh toan don TG-1",
                "vnp_Empty", "", "vnp_SecureHash", "abc"));
        assertThat(VnPaySigner.query(p)).isEqualTo("vnp_Amount=1000000&vnp_OrderInfo=Thanh+toan+don+TG-1&vnp_TxnRef=TG1");
    }

    @Test void signatureVerifiesAndDetectsTampering() {
        Map<String, String> p = new HashMap<>(Map.of("vnp_TxnRef", "TG1", "vnp_Amount", "1000000", "vnp_ResponseCode", "00"));
        p.put("vnp_SecureHash", VnPaySigner.sign("SECRET", p).toUpperCase());
        assertThat(VnPaySigner.verify("SECRET", p)).isTrue();
        assertThat(VnPaySigner.verify("OTHER", p)).isFalse();
        p.put("vnp_Amount", "1");
        assertThat(VnPaySigner.verify("SECRET", p)).isFalse();
    }
}
