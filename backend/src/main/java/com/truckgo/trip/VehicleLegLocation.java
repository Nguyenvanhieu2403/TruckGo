package com.truckgo.trip;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One accepted GPS fix of an extra vehicle's trip. */
@Entity
@Immutable
@Table(name = "vehicle_leg_locations")
public class VehicleLegLocation {
    @Id private UUID id;
    @Column(name = "leg_id", nullable = false) private UUID legId;
    @Column(nullable = false) private BigDecimal latitude;
    @Column(nullable = false) private BigDecimal longitude;
    @Column private BigDecimal accuracy;
    @Column private BigDecimal speed;
    @Column private BigDecimal heading;
    @Column(name = "recorded_at", nullable = false) private Instant recordedAt;
    @Column(name = "received_at", nullable = false) private Instant receivedAt;

    protected VehicleLegLocation() { }

    public VehicleLegLocation(UUID legId, BigDecimal latitude, BigDecimal longitude, BigDecimal accuracy, BigDecimal speed, BigDecimal heading,
                              Instant recordedAt, Instant receivedAt) {
        this.id = UUID.randomUUID();
        this.legId = legId;
        this.latitude = latitude;
        this.longitude = longitude;
        this.accuracy = accuracy;
        this.speed = speed;
        this.heading = heading;
        this.recordedAt = recordedAt;
        this.receivedAt = receivedAt;
    }

    public UUID getLegId() { return legId; }
    public BigDecimal getLatitude() { return latitude; }
    public BigDecimal getLongitude() { return longitude; }
    public BigDecimal getAccuracy() { return accuracy; }
    public BigDecimal getSpeed() { return speed; }
    public BigDecimal getHeading() { return heading; }
    public Instant getRecordedAt() { return recordedAt; }
}
