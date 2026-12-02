package com.truckgo.payment.bank;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One incoming (or ignored outgoing) transaction on the platform's bank account, as reported by SePay. */
@Entity
@Table(name = "bank_transfers")
public class BankTransfer {
    public enum Status { MATCHED, UNMATCHED, IGNORED, RESOLVED }

    @Id private UUID id;
    @Column(nullable = false, updatable = false) private String provider;
    @Column(name = "provider_txn_id", nullable = false, updatable = false) private String providerTxnId;
    @Column(updatable = false) private String bank;
    @Column(name = "account_number", updatable = false) private String accountNumber;
    @Column(name = "transaction_date", updatable = false) private String transactionDate;
    @Column(nullable = false, updatable = false) private BigDecimal amount;
    @Column(updatable = false) private String content;
    @Column(name = "reference_code", updatable = false) private String referenceCode;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private Status status;
    @Column(name = "payment_id") private UUID paymentId;
    @Column private String note;
    @Column(name = "received_at", nullable = false, updatable = false) private Instant receivedAt;
    @Column(name = "resolved_by") private UUID resolvedBy;
    @Column(name = "resolved_at") private Instant resolvedAt;

    protected BankTransfer() { }

    public BankTransfer(String provider, String providerTxnId, String bank, String accountNumber, String transactionDate, BigDecimal amount,
                        String content, String referenceCode, Instant now) {
        this.id = UUID.randomUUID();
        this.provider = provider;
        this.providerTxnId = providerTxnId;
        this.bank = cut(bank, 60);
        this.accountNumber = cut(accountNumber, 40);
        this.transactionDate = cut(transactionDate, 30);
        this.amount = amount;
        this.content = cut(content, 500);
        this.referenceCode = cut(referenceCode, 100);
        this.status = Status.UNMATCHED;
        this.receivedAt = now;
    }

    void matched(UUID paymentId, String note) { this.status = Status.MATCHED; this.paymentId = paymentId; this.note = cut(note, 500); }
    void unmatched(String note) { this.status = Status.UNMATCHED; this.note = cut(note, 500); }
    void ignored(String note, UUID by, Instant at) { this.status = Status.IGNORED; this.note = cut(note, 500); this.resolvedBy = by; this.resolvedAt = at; }
    void resolved(UUID paymentId, String note, UUID by, Instant at) {
        this.status = Status.RESOLVED; this.paymentId = paymentId; this.note = cut(note, 500); this.resolvedBy = by; this.resolvedAt = at;
    }

    private static String cut(String v, int max) { return v == null ? null : v.length() > max ? v.substring(0, max) : v; }

    public UUID getId() { return id; }
    public String getProvider() { return provider; }
    public String getProviderTxnId() { return providerTxnId; }
    public String getBank() { return bank; }
    public String getAccountNumber() { return accountNumber; }
    public String getTransactionDate() { return transactionDate; }
    public BigDecimal getAmount() { return amount; }
    public String getContent() { return content; }
    public String getReferenceCode() { return referenceCode; }
    public Status getStatus() { return status; }
    public UUID getPaymentId() { return paymentId; }
    public String getNote() { return note; }
    public Instant getReceivedAt() { return receivedAt; }
    public UUID getResolvedBy() { return resolvedBy; }
    public Instant getResolvedAt() { return resolvedAt; }
}
