package com.truckgo.payment.online;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payment_transactions")
public class PaymentTransaction {
    public enum Status { PENDING, SUCCEEDED, FAILED }

    @Id private UUID id;
    @Column(name = "payment_id", nullable = false, updatable = false) private UUID paymentId;
    @Column(nullable = false, updatable = false) private String provider;
    @Column(name = "txn_ref", nullable = false, updatable = false) private String txnRef;
    @Column(nullable = false, updatable = false) private BigDecimal amount;
    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING) @Column(nullable = false) private Status status;
    @Column(name = "provider_txn_no") private String providerTxnNo;
    @Column(name = "response_code") private String responseCode;
    @Column(name = "bank_code") private String bankCode;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;

    protected PaymentTransaction() { }

    PaymentTransaction(UUID paymentId, String provider, String txnRef, BigDecimal amount, Instant now) {
        this.id = UUID.randomUUID();
        this.paymentId = paymentId;
        this.provider = provider;
        this.txnRef = txnRef;
        this.amount = amount;
        this.status = Status.PENDING;
        this.createdAt = now;
        this.updatedAt = now;
    }

    void complete(boolean success, String providerTxnNo, String responseCode, String bankCode, Instant now) {
        this.status = success ? Status.SUCCEEDED : Status.FAILED;
        this.providerTxnNo = providerTxnNo;
        this.responseCode = responseCode;
        this.bankCode = bankCode;
        this.updatedAt = now;
    }

    void rememberProviderTxnNo(String providerTxnNo, Instant now) {
        this.providerTxnNo = providerTxnNo;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getPaymentId() { return paymentId; }
    public String getProvider() { return provider; }
    public String getTxnRef() { return txnRef; }
    public BigDecimal getAmount() { return amount; }
    public Status getStatus() { return status; }
    public String getProviderTxnNo() { return providerTxnNo; }
    public String getResponseCode() { return responseCode; }
    public Instant getCreatedAt() { return createdAt; }
}
