package com.truckgo.rating;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** One customer's rating of one driver for one completed order. Immutable once stored. */
@Entity
@Table(name = "driver_ratings")
public class DriverRating {
    @Id private UUID id;
    @Column(name = "shipment_id", nullable = false, updatable = false) private UUID shipmentId;
    @Column(name = "driver_id", nullable = false, updatable = false) private UUID driverId;
    @Column(name = "customer_id", nullable = false, updatable = false) private UUID customerId;
    @Column(nullable = false, updatable = false) private int stars;
    @Column(updatable = false) private String comment;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @Column(nullable = false) private boolean hidden;
    @Column(name = "hidden_reason") private String hiddenReason;
    @Column(name = "hidden_by") private UUID hiddenBy;
    @Column(name = "hidden_at") private Instant hiddenAt;

    /** Admin moderation: a hidden review is not shown to anyone but admins and does not count in averages. */
    public void hide(String reason, UUID adminId, Instant now) { hidden = true; hiddenReason = reason; hiddenBy = adminId; hiddenAt = now; }
    public void unhide() { hidden = false; hiddenReason = null; hiddenBy = null; hiddenAt = null; }
    public boolean isHidden() { return hidden; }
    public String getHiddenReason() { return hiddenReason; }
    public Instant getHiddenAt() { return hiddenAt; }

    protected DriverRating() { }

    public DriverRating(UUID shipmentId, UUID driverId, UUID customerId, int stars, String comment, Instant createdAt) {
        if (stars < 1 || stars > 5) throw new IllegalArgumentException("stars must be 1-5");
        this.id = UUID.randomUUID();
        this.shipmentId = shipmentId;
        this.driverId = driverId;
        this.customerId = customerId;
        this.stars = stars;
        this.comment = comment;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getShipmentId() { return shipmentId; }
    public UUID getDriverId() { return driverId; }
    public UUID getCustomerId() { return customerId; }
    public int getStars() { return stars; }
    public String getComment() { return comment; }
    public Instant getCreatedAt() { return createdAt; }
}
