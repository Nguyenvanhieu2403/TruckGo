package com.truckgo.payment;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Splits a paid order between the drivers who carried it: equal whole-đồng shares, the remainder going to the first
 * driver (the lead, lowest slot). Commission is split the same way, so the parts always add up to the payment exactly.
 */
public final class Settlement {
    public record Share(UUID driverId, BigDecimal gross, BigDecimal commission) {
        public BigDecimal earning() { return gross.subtract(commission); }
    }

    private Settlement() { }

    public static List<Share> split(BigDecimal amount, BigDecimal commission, List<UUID> drivers) {
        if (drivers.isEmpty()) throw new IllegalArgumentException("an order needs at least one driver to settle");
        if (amount.signum() < 0 || commission.signum() < 0 || commission.compareTo(amount) > 0)
            throw new IllegalArgumentException("invalid amount or commission");
        List<BigDecimal> gross = parts(amount, drivers.size());
        List<BigDecimal> fee = parts(commission, drivers.size());
        List<Share> shares = new ArrayList<>();
        for (int i = 0; i < drivers.size(); i++) shares.add(new Share(drivers.get(i), gross.get(i), fee.get(i)));
        return shares;
    }

    static List<BigDecimal> parts(BigDecimal total, int n) {
        BigDecimal whole = total.setScale(0, java.math.RoundingMode.UNNECESSARY);
        BigDecimal[] qr = whole.divideAndRemainder(BigDecimal.valueOf(n));
        List<BigDecimal> parts = new ArrayList<>();
        for (int i = 0; i < n; i++) parts.add(i == 0 ? qr[0].add(qr[1]) : qr[0]);
        return parts;
    }
}
