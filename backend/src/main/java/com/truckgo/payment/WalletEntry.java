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

/** One immutable line of a driver's ledger. The balance is the sum of the amounts. */
@Entity
@Table(name = "wallet_entries")
public class WalletEntry {
    @Id private UUID id;
    @Column(name = "driver_id", nullable = false, updatable = false) private UUID driverId;
    @Enumerated(EnumType.STRING) @Column(name = "entry_type", nullable = false, updatable = false) private WalletEntryType type;
    @Column(nullable = false, updatable = false) private BigDecimal amount;
    @Column(name = "shipment_id", updatable = false) private UUID shipmentId;
    @Column(name = "payout_id", updatable = false) private UUID payoutId;
    @Column(updatable = false) private String note;
    @Column(name = "created_by", updatable = false) private UUID createdBy;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;

    protected WalletEntry() { }

    public WalletEntry(UUID driverId, WalletEntryType type, BigDecimal amount, UUID shipmentId, UUID payoutId, String note, UUID createdBy, Instant createdAt) {
        if (amount.signum() == 0) throw new IllegalArgumentException("ledger amount must not be zero");
        this.id = UUID.randomUUID();
        this.driverId = driverId;
        this.type = type;
        this.amount = amount;
        this.shipmentId = shipmentId;
        this.payoutId = payoutId;
        this.note = note;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getDriverId() { return driverId; }
    public WalletEntryType getType() { return type; }
    public BigDecimal getAmount() { return amount; }
    public UUID getShipmentId() { return shipmentId; }
    public UUID getPayoutId() { return payoutId; }
    public String getNote() { return note; }
    public UUID getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
}
