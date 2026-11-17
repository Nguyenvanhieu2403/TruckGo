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
