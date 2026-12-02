package com.truckgo.invoice;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EInvoiceTest {
    private final Instant now = Instant.parse("2026-12-01T02:00:00Z");
    private final EInvoiceProperties props = new EInvoiceProperties("simulated", null, "0312345678", "Q1, TP HCM", null, null, null);

    private EInvoice invoice(String total) {
        return new EInvoice(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "simulated", InvoiceProfile.BuyerType.COMPANY, "Nguyễn A",
                "Công ty <ABC>", "0101234567", "Hà Nội", "a@b.vn", "Cước vận chuyển – đơn TG1", new BigDecimal(total), props.vatRate(), now);
    }

    @Test void vatIsDerivedFromInclusiveTotalAndAddsUp() {
        EInvoice i = invoice("1080000");
        assertThat(i.getAmountBeforeTax()).isEqualByComparingTo("1000000");
        assertThat(i.getVatAmount()).isEqualByComparingTo("80000");
        EInvoice odd = invoice("350001");
        assertThat(odd.getAmountBeforeTax().add(odd.getVatAmount())).isEqualByComparingTo("350001");
    }

    @Test void simulatedProviderNumbersAndEscapes() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), eq(Long.class))).thenReturn(42L);
        SimulatedEInvoiceProvider provider = new SimulatedEInvoiceProvider(jdbc);
        EInvoice i = invoice("1080000");
        EInvoiceProvider.Issued issued = provider.issue(i, props);
        assertThat(issued.invoiceNo()).isEqualTo("00000042");
        assertThat(issued.series()).isEqualTo("1C26TTG");
        i.issued(issued.series(), issued.invoiceNo(), issued.lookupCode(), issued.providerRef(), now);
        String html = new String(provider.document(i, props).content(), StandardCharsets.UTF_8);
        assertThat(html).contains("KHÔNG CÓ GIÁ TRỊ PHÁP LÝ").contains("Công ty &lt;ABC&gt;").doesNotContain("<ABC>").contains("1.000.000").contains("8%");
    }

    @Test void vatRateIsValidated() {
        assertThatThrownBy(() -> new EInvoiceProperties("simulated", null, null, null, null, BigDecimal.ONE, null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(new EInvoiceProperties(null, null, null, null, null, null, null).enabled()).isFalse();
    }
}
