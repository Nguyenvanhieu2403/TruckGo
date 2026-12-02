package com.truckgo.payment;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SettlementTest {
    private final UUID lead = UUID.randomUUID();
    private final UUID second = UUID.randomUUID();
    private final UUID third = UUID.randomUUID();

    @Test void oneDriverGetsEverythingMinusCommission() {
        List<Settlement.Share> shares = Settlement.split(new BigDecimal("1000000"), new BigDecimal("100000"), List.of(lead));
        assertThat(shares).hasSize(1);
        assertThat(shares.get(0).earning()).isEqualByComparingTo("900000");
    }

    @Test void remainderGoesToTheLeadAndPartsAddUp() {
        BigDecimal amount = new BigDecimal("1000001");
        BigDecimal commission = new BigDecimal("100000");
        List<Settlement.Share> shares = Settlement.split(amount, commission, List.of(lead, second, third));
        assertThat(shares.get(0).driverId()).isEqualTo(lead);
        assertThat(shares.get(0).gross()).isEqualByComparingTo("333335");
        assertThat(shares.get(1).gross()).isEqualByComparingTo("333333");
        assertThat(shares.get(0).commission()).isEqualByComparingTo("33334");
        assertThat(shares.stream().map(Settlement.Share::gross).reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo(amount);
        assertThat(shares.stream().map(Settlement.Share::commission).reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo(commission);
    }

    @Test void zeroCommissionKeepsTheWholeAmount() {
        assertThat(Settlement.split(new BigDecimal("500000"), BigDecimal.ZERO, List.of(lead)).get(0).earning()).isEqualByComparingTo("500000");
    }

    @Test void rejectsInvalidInput() {
        assertThatThrownBy(() -> Settlement.split(BigDecimal.TEN, BigDecimal.ONE, List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Settlement.split(BigDecimal.ONE, BigDecimal.TEN, List.of(lead))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void paymentRoundsToWholeDongAndSnapshotsCommission() {
        ShipmentPayment p = new ShipmentPayment(UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("476000.40"), new BigDecimal("0.10"), java.time.Instant.now());
        assertThat(p.getAmount()).isEqualByComparingTo("476000");
        assertThat(p.getCommissionAmount()).isEqualByComparingTo("47600");
        assertThat(p.getStatus()).isEqualTo(PaymentStatus.PENDING);
    }

    @Test void csvCellsAreQuotedAndCannotStartAFormula() {
        assertThat(FinanceReportService.cell("=HYPERLINK(\"x\")")).isEqualTo("\"'=HYPERLINK(\"\"x\"\")\"");
        assertThat(FinanceReportService.cell("Nguyễn, Văn A")).isEqualTo("\"Nguyễn, Văn A\"");
        assertThat(FinanceReportService.cell(null)).isEmpty();
    }

    @Test void commissionRateMustBeAFraction() {
        assertThatThrownBy(() -> new FinanceProperties(new BigDecimal("1.5"), null, null, null, null, null, null)).isInstanceOf(IllegalArgumentException.class);
        FinanceProperties defaults = new FinanceProperties(null, null, null, "", null, null, null);
        assertThat(defaults.commissionRate()).isEqualByComparingTo("0.10");
        assertThat(defaults.bankConfigured()).isFalse();
    }
}
