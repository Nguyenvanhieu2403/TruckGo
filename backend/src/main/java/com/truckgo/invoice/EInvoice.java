package com.truckgo.invoice;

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

/** A VAT invoice for one paid order, with the buyer details and amounts snapshotted when it was requested. */
@Entity
@Table(name = "einvoices")
public class EInvoice {
    public enum Status { PENDING, ISSUED, FAILED, CANCELLED }

    @Id private UUID id;
    @Column(name = "payment_id", nullable = false, updatable = false) private UUID paymentId;
    @Column(name = "shipment_id", nullable = false, updatable = false) private UUID shipmentId;
    @Column(name = "customer_id", nullable = false, updatable = false) private UUID customerId;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private Status status;
    @Column(nullable = false, updatable = false) private String provider;
    @Enumerated(EnumType.STRING) @Column(name = "buyer_type", nullable = false, updatable = false) private InvoiceProfile.BuyerType buyerType;
    @Column(name = "buyer_name", updatable = false) private String buyerName;
    @Column(name = "company_name", updatable = false) private String companyName;
    @Column(name = "tax_code", updatable = false) private String taxCode;
    @Column(updatable = false) private String address;
    @Column(updatable = false) private String email;
    @Column(name = "item_name", nullable = false, updatable = false) private String itemName;
    @Column(name = "amount_before_tax", nullable = false, updatable = false) private BigDecimal amountBeforeTax;
    @Column(name = "vat_rate", nullable = false, updatable = false) private BigDecimal vatRate;
    @Column(name = "vat_amount", nullable = false, updatable = false) private BigDecimal vatAmount;
    @Column(name = "total_amount", nullable = false, updatable = false) private BigDecimal totalAmount;
    @Column private String series;
    @Column(name = "invoice_no") private String invoiceNo;
    @Column(name = "lookup_code") private String lookupCode;
    @Column(name = "provider_ref") private String providerRef;
    @Column(name = "issued_at") private Instant issuedAt;
    @Column(name = "failure_reason") private String failureReason;
    @Column(name = "cancelled_at") private Instant cancelledAt;
    @Column(name = "cancel_reason") private String cancelReason;
    @Column(name = "cancelled_by") private UUID cancelledBy;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;
    @Version private long version;

    protected EInvoice() { }

    /** total is VAT-inclusive (the order price); the pre-tax amount is derived and the VAT is the remainder, so the parts add up. */
    public EInvoice(UUID paymentId, UUID shipmentId, UUID customerId, String provider, InvoiceProfile.BuyerType buyerType, String buyerName, String companyName,
                    String taxCode, String address, String email, String itemName, BigDecimal total, BigDecimal vatRate, Instant now) {
        this.id = UUID.randomUUID();
        this.paymentId = paymentId;
        this.shipmentId = shipmentId;
        this.customerId = customerId;
        this.provider = provider;
        this.status = Status.PENDING;
        this.buyerType = buyerType;
        this.buyerName = buyerName;
        this.companyName = companyName;
        this.taxCode = taxCode;
        this.address = address;
        this.email = email;
        this.itemName = itemName;
        this.totalAmount = total.setScale(0, RoundingMode.HALF_UP);
        this.vatRate = vatRate;
        this.amountBeforeTax = totalAmount.divide(BigDecimal.ONE.add(vatRate), 0, RoundingMode.HALF_UP);
        this.vatAmount = totalAmount.subtract(amountBeforeTax);
        this.createdAt = now;
        this.updatedAt = now;
    }

    void issued(String series, String invoiceNo, String lookupCode, String providerRef, Instant now) {
        this.status = Status.ISSUED;
        this.series = series;
        this.invoiceNo = invoiceNo;
        this.lookupCode = lookupCode;
        this.providerRef = providerRef;
        this.issuedAt = now;
        this.failureReason = null;
        this.updatedAt = now;
    }

    void failed(String reason, Instant now) {
        this.status = Status.FAILED;
        this.failureReason = reason == null ? null : reason.length() > 500 ? reason.substring(0, 500) : reason;
        this.updatedAt = now;
    }

    void retrying(Instant now) { this.status = Status.PENDING; this.updatedAt = now; }

    void cancelled(String reason, UUID by, Instant now) {
        this.status = Status.CANCELLED;
        this.cancelReason = reason;
        this.cancelledBy = by;
        this.cancelledAt = now;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getPaymentId() { return paymentId; }
    public UUID getShipmentId() { return shipmentId; }
    public UUID getCustomerId() { return customerId; }
    public Status getStatus() { return status; }
    public String getProvider() { return provider; }
    public InvoiceProfile.BuyerType getBuyerType() { return buyerType; }
    public String getBuyerName() { return buyerName; }
    public String getCompanyName() { return companyName; }
    public String getTaxCode() { return taxCode; }
    public String getAddress() { return address; }
    public String getEmail() { return email; }
    public String getItemName() { return itemName; }
    public BigDecimal getAmountBeforeTax() { return amountBeforeTax; }
    public BigDecimal getVatRate() { return vatRate; }
    public BigDecimal getVatAmount() { return vatAmount; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public String getSeries() { return series; }
    public String getInvoiceNo() { return invoiceNo; }
    public String getLookupCode() { return lookupCode; }
    public String getProviderRef() { return providerRef; }
    public Instant getIssuedAt() { return issuedAt; }
    public String getFailureReason() { return failureReason; }
    public Instant getCancelledAt() { return cancelledAt; }
    public String getCancelReason() { return cancelReason; }
    public Instant getCreatedAt() { return createdAt; }
}
