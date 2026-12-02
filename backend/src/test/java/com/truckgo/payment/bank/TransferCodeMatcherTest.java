package com.truckgo.payment.bank;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TransferCodeMatcherTest {
    @Test void findsCodeAfterPrefixEvenWhenBankMangledIt() {
        assertThat(TransferCodeMatcher.find("TRUCKGO TG261105-7KQ3MX", "TRUCKGO")).contains("TG261105-7KQ3MX");
        assertThat(TransferCodeMatcher.find("MBVCB.3278907687.truckgo tg2611057kq3mx.CT tu 0123 NGUYEN VAN A", "TRUCKGO")).contains("TG261105-7KQ3MX");
        assertThat(TransferCodeMatcher.find("Thanh toán TRUCKGO-TG261105-7KQ3MX chuyển tiền", "TRUCKGO")).contains("TG261105-7KQ3MX");
    }

    @Test void acceptsBareCodeAndRejectsNoise() {
        assertThat(TransferCodeMatcher.find("ck don TG261105-ABCDEF", "TRUCKGO")).contains("TG261105-ABCDEF");
        assertThat(TransferCodeMatcher.find("chuyen tien an trua", "TRUCKGO")).isEmpty();
        assertThat(TransferCodeMatcher.find(null, "TRUCKGO")).isEmpty();
    }
}
