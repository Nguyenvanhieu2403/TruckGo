package com.truckgo.payment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A driver's request to be paid part of their balance, processed by an admin. */
@Entity
@Table(name = "driver_payouts")
public class DriverPayout {
    @Id private UUID id;
    @Column(name = "driver_id", nullable = false, updatable = false) private UUID driverId;
    @Column(nullable = false, updatable = false) private BigDecimal amount;
    @Column(name = "bank_name", nullable = false, updatable = false) private String bankName;
    @Column(name = "account_number", nullable = false, updatable = false) private String accountNumber;
    @Column(name = "account_holder", nullable = false, updatable = false) private String accountHolder;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private PayoutStatus status;
    @Column(name = "transfer_reference") private String transferReference;
    @Column(name = "rejection_reason") private String rejectionReason;
    @Column(name = "requested_at", nullable = false, updatable = false) private Instant requestedAt;
    @Column(name = "processed_at") private Instant processedAt;
    @Column(name = "processed_by") private UUID processedBy;
    @Version private long version;

    protected DriverPayout() { }

    public DriverPayout(UUID driverId, BigDecimal amount, String bankName, String accountNumber, String accountHolder, Instant now) {
        this.id = UUID.randomUUID();
        this.driverId = driverId;
        this.amount = amount;
        this.bankName = bankName;
        this.accountNumber = accountNumber;
        this.accountHolder = accountHolder;
        this.status = PayoutStatus.REQUESTED;
        this.requestedAt = now;
    }

    public void paid(UUID adminId, String reference, Instant now) { finish(PayoutStatus.PAID, adminId, now); transferReference = reference; }
    public void rejected(UUID adminId, String reason, Instant now) { finish(PayoutStatus.REJECTED, adminId, now); rejectionReason = reason; }
    public void cancelled(UUID driverUserId, Instant now) { finish(PayoutStatus.CANCELLED, driverUserId, now); }

    private void finish(PayoutStatus target, UUID by, Instant now) {
        status = target;
        processedBy = by;
        processedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getDriverId() { return driverId; }
    public BigDecimal getAmount() { return amount; }
    public String getBankName() { return bankName; }
    public String getAccountNumber() { return accountNumber; }
    public String getAccountHolder() { return accountHolder; }
    public PayoutStatus getStatus() { return status; }
    public String getTransferReference() { return transferReference; }
    public String getRejectionReason() { return rejectionReason; }
    public Instant getRequestedAt() { return requestedAt; }
    public Instant getProcessedAt() { return processedAt; }
}
