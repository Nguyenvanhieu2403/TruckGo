package com.truckgo.invoice;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** A customer's invoicing details (individual or company with tax code), reused for every invoice. */
@Entity
@Table(name = "invoice_profiles")
public class InvoiceProfile {
    public enum BuyerType { PERSONAL, COMPANY }

    @Id @Column(name = "user_id") private UUID userId;
    @Enumerated(EnumType.STRING) @Column(name = "buyer_type", nullable = false) private BuyerType buyerType;
    @Column(name = "buyer_name") private String buyerName;
    @Column(name = "company_name") private String companyName;
    @Column(name = "tax_code") private String taxCode;
    @Column private String address;
    @Column private String email;
    @Column(name = "auto_issue", nullable = false) private boolean autoIssue;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;

    protected InvoiceProfile() { }

    public InvoiceProfile(UUID userId) { this.userId = userId; }

    public void update(BuyerType type, String buyerName, String companyName, String taxCode, String address, String email, boolean autoIssue, Instant now) {
        this.buyerType = type;
        this.buyerName = buyerName;
        this.companyName = companyName;
        this.taxCode = taxCode;
        this.address = address;
        this.email = email;
        this.autoIssue = autoIssue;
        this.updatedAt = now;
    }

    public UUID getUserId() { return userId; }
    public BuyerType getBuyerType() { return buyerType; }
    public String getBuyerName() { return buyerName; }
    public String getCompanyName() { return companyName; }
    public String getTaxCode() { return taxCode; }
    public String getAddress() { return address; }
    public String getEmail() { return email; }
    public boolean isAutoIssue() { return autoIssue; }
}
