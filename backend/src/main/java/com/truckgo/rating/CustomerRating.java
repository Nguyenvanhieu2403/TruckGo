package com.truckgo.rating;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** A driver's rating of the customer of an order they carried. */
@Entity
@Table(name = "customer_ratings")
public class CustomerRating {
    @Id private UUID id;
    @Column(name = "shipment_id", nullable = false, updatable = false) private UUID shipmentId;
    @Column(name = "customer_id", nullable = false, updatable = false) private UUID customerId;
    @Column(name = "driver_id", nullable = false, updatable = false) private UUID driverId;
    @Column(nullable = false, updatable = false) private int stars;
    @Column(updatable = false) private String comment;
    @Column(nullable = false) private boolean hidden;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;

    protected CustomerRating() { }

    public CustomerRating(UUID shipmentId, UUID customerId, UUID driverId, int stars, String comment, Instant createdAt) {
        this.id = UUID.randomUUID();
        this.shipmentId = shipmentId;
        this.customerId = customerId;
        this.driverId = driverId;
        this.stars = stars;
        this.comment = comment;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getShipmentId() { return shipmentId; }
    public UUID getCustomerId() { return customerId; }
    public UUID getDriverId() { return driverId; }
    public int getStars() { return stars; }
    public String getComment() { return comment; }
    public boolean isHidden() { return hidden; }
    public Instant getCreatedAt() { return createdAt; }
}
