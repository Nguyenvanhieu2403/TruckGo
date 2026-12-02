package com.truckgo.payment;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CommissionPolicyTest {
    private final Instant now = Instant.parse("2026-12-01T00:00:00Z");
    private final CommissionRuleRepository repo = mock(CommissionRuleRepository.class);
    private final FinanceProperties props = new FinanceProperties(new BigDecimal("0.10"), null, null, null, null, null, null);
    private final CommissionPolicy policy = new CommissionPolicy(repo, props, null, Clock.systemUTC());

    @Test void provinceKeysIgnoreAccentsAndPrefixes() {
        assertThat(ProvinceKey.of("Thành phố Hồ Chí Minh")).isEqualTo("ho chi minh");
        assertThat(ProvinceKey.of("TP. HCM")).isEqualTo("ho chi minh");
        assertThat(ProvinceKey.of("Tỉnh Bắc Ninh")).isEqualTo("bac ninh");
        assertThat(ProvinceKey.of("Hà Nội")).isEqualTo("ha noi");
        assertThat(ProvinceKey.of("Đà Nẵng")).isEqualTo("da nang");
        assertThat(ProvinceKey.of("  ")).isNull();
    }

    @Test void mostSpecificRuleWins() {
        CommissionRule any = new CommissionRule(null, null, new BigDecimal("0.09"), null, now);
        CommissionRule truck = new CommissionRule("TRUCK_5T", null, new BigDecimal("0.08"), null, now);
        CommissionRule hcm = new CommissionRule(null, "TP HCM", new BigDecimal("0.12"), null, now);
        CommissionRule truckHcm = new CommissionRule("TRUCK_5T", "Hồ Chí Minh", new BigDecimal("0.07"), null, now);
        when(repo.findByActiveTrue()).thenReturn(List.of(any, truck, hcm, truckHcm));

        assertThat(policy.resolve("TRUCK_5T", "ho chi minh").rate()).isEqualByComparingTo("0.07");
        assertThat(policy.resolve("VAN", "ho chi minh").rate()).isEqualByComparingTo("0.12");
        assertThat(policy.resolve("TRUCK_5T", "ha noi").rate()).isEqualByComparingTo("0.08");
        assertThat(policy.resolve("VAN", "ha noi").ruleId()).isEqualTo(any.getId());
    }

    @Test void fallsBackToConfiguredRate() {
        when(repo.findByActiveTrue()).thenReturn(List.of(new CommissionRule("VAN", null, new BigDecimal("0.2"), null, now)));
        CommissionPolicy.Resolved r = policy.resolve("TRUCK_5T", null);
        assertThat(r.rate()).isEqualByComparingTo("0.10");
        assertThat(r.ruleId()).isNull();
    }

    @Test void weightedSplitFollowsPayloadAndAddsUp() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        List<Settlement.Share> shares = Settlement.splitWeighted(new BigDecimal("1000001"), new BigDecimal("100000"), List.of(a, b), List.of(5000, 2500));
        assertThat(shares.get(0).gross()).isEqualByComparingTo("666668");
        assertThat(shares.get(1).gross()).isEqualByComparingTo("333333");
        assertThat(shares.get(0).commission().add(shares.get(1).commission())).isEqualByComparingTo("100000");
        assertThat(shares.get(0).gross().add(shares.get(1).gross())).isEqualByComparingTo("1000001");
    }

    @Test void weightedSplitWithMissingPayloadIsEqual() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        List<Integer> weights = java.util.Arrays.asList(5000, null);
        List<Settlement.Share> shares = Settlement.splitWeighted(new BigDecimal("1000"), BigDecimal.ZERO, List.of(a, b), weights);
        assertThat(shares.get(1).gross()).isEqualByComparingTo("500");
    }
}
