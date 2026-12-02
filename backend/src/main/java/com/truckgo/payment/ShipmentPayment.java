package com.truckgo.payment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.UUID;

/** What the customer owes for one completed order, and how it was paid. */
@Entity
@Table(name = "shipment_payments")
public class ShipmentPayment {
    @Id private UUID id;
    @Column(name = "shipment_id", nullable = false, updatable = false) private UUID shipmentId;
    @Column(name = "customer_id", nullable = false, updatable = false) private UUID customerId;
    @Column(nullable = false, updatable = false) private BigDecimal amount;
    @Column(name = "commission_rate", nullable = false, updatable = false) private BigDecimal commissionRate;
    @Column(name = "commission_amount", nullable = false, updatable = false) private BigDecimal commissionAmount;
    @Column(name = "commission_rule_id", updatable = false) private UUID commissionRuleId;
    @Enumerated(EnumType.STRING) @Column(name = "split_mode", nullable = false, updatable = false) private FinanceProperties.SplitMode splitMode = FinanceProperties.SplitMode.EQUAL;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private PaymentStatus status;
    @Enumerated(EnumType.STRING) private PaymentMethod method;
    @Column(name = "transfer_reference") private String transferReference;
    @Column(name = "rejection_reason") private String rejectionReason;
    @Column(name = "reported_at") private Instant reportedAt;
    @Column(name = "paid_at") private Instant paidAt;
    @Column(name = "confirmed_by") private UUID confirmedBy;
    @Column(name = "collected_by_driver") private UUID collectedByDriver;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;
    @Version private long version;

    protected ShipmentPayment() { }

    public ShipmentPayment(UUID shipmentId, UUID customerId, BigDecimal price, BigDecimal commissionRate, Instant now) {
        this.id = UUID.randomUUID();
        this.shipmentId = shipmentId;
        this.customerId = customerId;
        this.amount = price.setScale(0, RoundingMode.HALF_UP);
        this.commissionRate = commissionRate;
        this.commissionAmount = amount.multiply(commissionRate).setScale(0, RoundingMode.HALF_UP);
        this.status = PaymentStatus.PENDING;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public ShipmentPayment(UUID shipmentId, UUID customerId, BigDecimal price, CommissionPolicy.Resolved commission, FinanceProperties.SplitMode splitMode, Instant now) {
        this(shipmentId, customerId, price, commission.rate(), now);
        this.commissionRuleId = commission.ruleId();
        this.splitMode = splitMode;
    }

    public void reportTransfer(String reference, Instant now) {
        status = PaymentStatus.AWAITING_CONFIRMATION;
        method = PaymentMethod.BANK_TRANSFER;
        transferReference = reference;
        rejectionReason = null;
        reportedAt = now;
        updatedAt = now;
    }

    public void rejectTransfer(String reason, Instant now) {
        status = PaymentStatus.PENDING;
        method = null;
        rejectionReason = reason;
        updatedAt = now;
    }

    public void paidByTransfer(UUID adminId, Instant now) {
        status = PaymentStatus.PAID;
        paidAt = now;
        confirmedBy = adminId;
        updatedAt = now;
    }

    /** Paid by a bank transfer seen on the platform's account statement (SePay), matched automatically or by an admin. */
    public void paidByBankStatement(String reference, UUID confirmedByUserId, Instant now) {
        status = PaymentStatus.PAID;
        method = PaymentMethod.BANK_TRANSFER;
        transferReference = reference;
        rejectionReason = null;
        paidAt = now;
        confirmedBy = confirmedByUserId;
        updatedAt = now;
    }

    public void paidOnline(String gatewayReference, Instant now) {
        status = PaymentStatus.PAID;
        method = PaymentMethod.ONLINE;
        transferReference = gatewayReference;
        rejectionReason = null;
        paidAt = now;
        updatedAt = now;
    }

    public void paidInCash(UUID driverId, UUID confirmedByUserId, Instant now) {
        status = PaymentStatus.PAID;
        method = PaymentMethod.CASH;
        transferReference = null;
        rejectionReason = null;
        collectedByDriver = driverId;
        confirmedBy = confirmedByUserId;
        paidAt = now;
        updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getShipmentId() { return shipmentId; }
    public UUID getCustomerId() { return customerId; }
    public BigDecimal getAmount() { return amount; }
    public BigDecimal getCommissionRate() { return commissionRate; }
    public UUID getCommissionRuleId() { return commissionRuleId; }
    public FinanceProperties.SplitMode getSplitMode() { return splitMode; }
    public BigDecimal getCommissionAmount() { return commissionAmount; }
    public PaymentStatus getStatus() { return status; }
    public PaymentMethod getMethod() { return method; }
    public String getTransferReference() { return transferReference; }
    public String getRejectionReason() { return rejectionReason; }
    public Instant getReportedAt() { return reportedAt; }
    public Instant getPaidAt() { return paidAt; }
    public UUID getConfirmedBy() { return confirmedBy; }
    public UUID getCollectedByDriver() { return collectedByDriver; }
    public Instant getCreatedAt() { return createdAt; }
}
