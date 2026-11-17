package com.truckgo.payment;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;

/**
 * app.finance.*: commissionRate is the platform's share of each order (0–1), snapshotted on every payment.
 * The bank fields are shown to customers who pay by transfer. payoutMinimum is the smallest payout a driver can request.
 */
@ConfigurationProperties("app.finance")
public record FinanceProperties(BigDecimal commissionRate, BigDecimal payoutMinimum, String bankName, String bankAccountNumber, String bankAccountHolder,
                                String transferPrefix) {
    public FinanceProperties {
        if (commissionRate == null) commissionRate = new BigDecimal("0.10");
        if (commissionRate.signum() < 0 || commissionRate.compareTo(BigDecimal.ONE) > 0)
            throw new IllegalArgumentException("app.finance.commission-rate must be between 0 and 1");
        if (payoutMinimum == null) payoutMinimum = new BigDecimal("50000");
        if (transferPrefix == null || transferPrefix.isBlank()) transferPrefix = "TRUCKGO";
    }

    public boolean bankConfigured() {
        return bankAccountNumber != null && !bankAccountNumber.isBlank();
    }
}
