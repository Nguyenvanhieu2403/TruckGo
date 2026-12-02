package com.truckgo.dispute;

import com.truckgo.common.exception.ConflictException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "disputes")
public class Dispute {
    public enum Category { DAMAGED_GOODS, LOST_GOODS, LATE_DELIVERY, OVERCHARGED, DRIVER_BEHAVIOR, PAYMENT, OTHER }
    public enum Status { OPEN, IN_REVIEW, RESOLVED, REJECTED;
        public boolean isOpen() { return this == OPEN || this == IN_REVIEW; } }

    @Id private UUID id;
    @Column(name = "shipment_id", nullable = false, updatable = false) private UUID shipmentId;
    @Column(name = "customer_id", nullable = false, updatable = false) private UUID customerId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, updatable = false) private Category category;
    @Column(nullable = false, updatable = false) private String description;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private Status status;
    @Column private String resolution;
    @Column(name = "refund_id") private UUID refundId;
    @Column(name = "resolved_by") private UUID resolvedBy;
    @Column(name = "resolved_at") private Instant resolvedAt;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;
    @Version private long version;

    protected Dispute() { }

    Dispute(UUID shipmentId, UUID customerId, Category category, String description, Instant now) {
        this.id = UUID.randomUUID();
        this.shipmentId = shipmentId;
        this.customerId = customerId;
        this.category = category;
        this.description = description;
        this.status = Status.OPEN;
        this.createdAt = now;
        this.updatedAt = now;
    }

    void startReview(Instant now) {
        if (status != Status.OPEN) throw new ConflictException("Khiếu nại không ở trạng thái mới");
        status = Status.IN_REVIEW;
        updatedAt = now;
    }

    void close(boolean accepted, String resolution, UUID refundId, UUID adminId, Instant now) {
        if (!status.isOpen()) throw new ConflictException("Khiếu nại đã được xử lý");
        this.status = accepted ? Status.RESOLVED : Status.REJECTED;
        this.resolution = resolution;
        this.refundId = refundId;
        this.resolvedBy = adminId;
        this.resolvedAt = now;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getShipmentId() { return shipmentId; }
    public UUID getCustomerId() { return customerId; }
    public Category getCategory() { return category; }
    public String getDescription() { return description; }
    public Status getStatus() { return status; }
    public String getResolution() { return resolution; }
    public UUID getRefundId() { return refundId; }
    public UUID getResolvedBy() { return resolvedBy; }
    public Instant getResolvedAt() { return resolvedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
