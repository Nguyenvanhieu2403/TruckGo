package com.truckgo.trip;

import com.truckgo.common.exception.BusinessRuleException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VehicleLegTest {
    private final Instant t0 = Instant.parse("2026-12-01T01:00:00Z");

    private VehicleLeg leg() { return new VehicleLeg(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 2, t0); }

    @Test void movesStrictlyInOrder() {
        VehicleLeg l = leg();
        assertThatThrownBy(() -> l.pickUp(t0)).isInstanceOf(BusinessRuleException.class);
        l.arrive(t0);
        l.pickUp(t0.plusSeconds(60));
        l.start(t0.plusSeconds(120));
        assertThatThrownBy(() -> l.confirm(t0, null, null)).isInstanceOf(BusinessRuleException.class);
        l.deliver(t0.plusSeconds(3600));
        l.issueCode("hash", t0.plusSeconds(7200), 3, t0.plusSeconds(3600));
        l.confirm(t0.plusSeconds(3700), UUID.randomUUID(), "ok");
        assertThat(l.isDone()).isTrue();
        assertThat(l.getOtpHash()).isNull();
    }

    @Test void codeLocksAfterMaxAttempts() {
        VehicleLeg l = leg();
        l.issueCode("hash", t0.plusSeconds(600), 2, t0);
        assertThat(l.failCode(t0)).isFalse();
        assertThat(l.failCode(t0)).isTrue();
        assertThat(l.codeAttemptsLeft()).isZero();
        assertThat(l.isCodeExpiredAt(t0.plusSeconds(600))).isTrue();
    }

    @Test void adminCanConfirmFromAnyOpenState() {
        VehicleLeg l = leg();
        l.forceConfirm(t0, UUID.randomUUID(), "lost phone");
        assertThat(l.getStatus()).isEqualTo(VehicleLeg.Status.CONFIRMED);
        assertThat(l.getDeliveredAt()).isEqualTo(t0);
        assertThatThrownBy(() -> l.forceConfirm(t0, null, "again")).isInstanceOf(BusinessRuleException.class);
    }

    @Test void recordsLatestFix() {
        VehicleLeg l = leg();
        l.recordFix(new BigDecimal("10.77"), new BigDecimal("106.70"), BigDecimal.TEN, t0, t0.plusSeconds(1));
        assertThat(l.getLastRecordedAt()).isEqualTo(t0);
        assertThat(l.getLastLatitude()).isEqualByComparingTo("10.77");
    }
}
