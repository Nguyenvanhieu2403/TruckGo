package com.truckgo.payment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payment_refunds")
public class PaymentRefund {
    @Id private UUID id;
    @Column(name = "payment_id", nullable = false, updatable = false) private UUID paymentId;
    @Column(name = "shipment_id", nullable = false, updatable = false) private UUID shipmentId;
    @Column(nullable = false, updatable = false) private BigDecimal amount;
    @Enumerated(EnumType.STRING) @Column(nullable = false, updatable = false) private PaymentMethod method;
    @Column(updatable = false) private String reference;
    @Column(nullable = false, updatable = false) private String reason;
    @Column(name = "driver_deduction", nullable = false, updatable = false) private BigDecimal driverDeduction;
    @Column(name = "dispute_id", updatable = false) private UUID disputeId;
    @Column(name = "created_by", nullable = false, updatable = false) private UUID createdBy;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @Column(updatable = false) private String gateway;
    @Column(name = "gateway_refund_id", updatable = false) private String gatewayRefundId;
    @Column(name = "gateway_status", updatable = false) private String gatewayStatus;

    protected PaymentRefund() { }

    public PaymentRefund(UUID paymentId, UUID shipmentId, BigDecimal amount, PaymentMethod method, String reference, String reason,
                         BigDecimal driverDeduction, UUID disputeId, UUID createdBy, Instant now) {
        this.id = UUID.randomUUID();
        this.paymentId = paymentId;
        this.shipmentId = shipmentId;
        this.amount = amount;
        this.method = method;
        this.reference = reference;
        this.reason = reason;
        this.driverDeduction = driverDeduction;
        this.disputeId = disputeId;
        this.createdBy = createdBy;
        this.createdAt = now;
    }

    public UUID getId() { return id; }
    public UUID getPaymentId() { return paymentId; }
    public UUID getShipmentId() { return shipmentId; }
    public BigDecimal getAmount() { return amount; }
    public PaymentMethod getMethod() { return method; }
    public String getReference() { return reference; }
    public String getReason() { return reason; }
    public BigDecimal getDriverDeduction() { return driverDeduction; }
    public UUID getDisputeId() { return disputeId; }
    public UUID getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }

    /** Set before the row is first saved, for refunds sent through an online gateway. */
    void viaGateway(String gateway, String refundId, String status) {
        this.gateway = gateway;
        this.gatewayRefundId = refundId;
        this.gatewayStatus = status;
    }

    public String getGateway() { return gateway; }
    public String getGatewayRefundId() { return gatewayRefundId; }
    public String getGatewayStatus() { return gatewayStatus; }
}
