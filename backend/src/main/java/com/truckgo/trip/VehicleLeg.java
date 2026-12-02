package com.truckgo.trip;

import com.truckgo.common.exception.BusinessRuleException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * The trip of one extra vehicle of a multi-vehicle order (Sprint 9). Moves strictly ASSIGNED → ARRIVED → PICKED_UP →
 * IN_TRANSIT → DELIVERED → CONFIRMED; delivering issues a one-time code for this vehicle only, stored as an HMAC
 * bound to the leg id. The lead vehicle keeps using the order's own status.
 */
@Entity
@Table(name = "vehicle_legs")
public class VehicleLeg {
    public enum Status { ASSIGNED, ARRIVED, PICKED_UP, IN_TRANSIT, DELIVERED, CONFIRMED }

    @Id private UUID id;
    @Column(name = "shipment_id", nullable = false, updatable = false) private UUID shipmentId;
    @Column(name = "assignment_id", nullable = false, updatable = false) private UUID assignmentId;
    @Column(name = "driver_id", nullable = false, updatable = false) private UUID driverId;
    @Column(name = "vehicle_id", nullable = false, updatable = false) private UUID vehicleId;
    @Column(name = "slot_no", nullable = false, updatable = false) private int slotNo;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private Status status;
    @Column(name = "arrived_at") private Instant arrivedAt;
    @Column(name = "picked_up_at") private Instant pickedUpAt;
    @Column(name = "started_at") private Instant startedAt;
    @Column(name = "delivered_at") private Instant deliveredAt;
    @Column(name = "confirmed_at") private Instant confirmedAt;
    @Column(name = "confirmed_by") private UUID confirmedBy;
    @Column(name = "confirm_note") private String confirmNote;
    @Column(name = "last_latitude") private BigDecimal lastLatitude;
    @Column(name = "last_longitude") private BigDecimal lastLongitude;
    @Column(name = "last_accuracy") private BigDecimal lastAccuracy;
    @Column(name = "last_recorded_at") private Instant lastRecordedAt;
    @Column(name = "last_received_at") private Instant lastReceivedAt;
    @Column(name = "sharing_paused", nullable = false) private boolean sharingPaused;
    @Column(name = "otp_hash") private String otpHash;
    @Column(name = "otp_expires_at") private Instant otpExpiresAt;
    @Column(name = "otp_failed", nullable = false) private int otpFailed;
    @Column(name = "otp_max_attempts", nullable = false) private int otpMaxAttempts;
    @Column(name = "otp_send_count", nullable = false) private int otpSendCount;
    @Column(name = "otp_last_sent_at") private Instant otpLastSentAt;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;
    @Version private long version;

    protected VehicleLeg() { }

    public VehicleLeg(UUID shipmentId, UUID assignmentId, UUID driverId, UUID vehicleId, int slotNo, Instant now) {
        this.id = UUID.randomUUID();
        this.shipmentId = shipmentId;
        this.assignmentId = assignmentId;
        this.driverId = driverId;
        this.vehicleId = vehicleId;
        this.slotNo = slotNo;
        this.status = Status.ASSIGNED;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void arrive(Instant now) { move(Status.ASSIGNED, Status.ARRIVED, now); arrivedAt = now; }
    public void pickUp(Instant now) { move(Status.ARRIVED, Status.PICKED_UP, now); pickedUpAt = now; }
    public void start(Instant now) { move(Status.PICKED_UP, Status.IN_TRANSIT, now); startedAt = now; sharingPaused = false; }
    public void deliver(Instant now) { move(Status.IN_TRANSIT, Status.DELIVERED, now); deliveredAt = now; }

    public void issueCode(String hash, Instant expiresAt, int maxAttempts, Instant now) {
        otpHash = hash;
        otpExpiresAt = expiresAt;
        otpFailed = 0;
        otpMaxAttempts = maxAttempts;
        otpSendCount++;
        otpLastSentAt = now;
        updatedAt = now;
    }

    /** One wrong guess; true when the code is now locked. */
    public boolean failCode(Instant now) {
        otpFailed++;
        updatedAt = now;
        return isCodeLocked();
    }

    public void confirm(Instant now, UUID by, String note) {
        move(Status.DELIVERED, Status.CONFIRMED, now);
        confirmedAt = now;
        confirmedBy = by;
        confirmNote = note;
        otpHash = null;
    }

    /** Admin override when the receiver cannot confirm by code; allowed from DELIVERED or earlier states. */
    public void forceConfirm(Instant now, UUID by, String note) {
        if (status == Status.CONFIRMED) throw BusinessRuleException.conflict(TripErrors.INVALID_TRIP_STATUS, "Xe này đã được xác nhận");
        if (deliveredAt == null) deliveredAt = now;
        status = Status.CONFIRMED;
        confirmedAt = now;
        confirmedBy = by;
        confirmNote = note;
        otpHash = null;
        updatedAt = now;
    }

    public void recordFix(BigDecimal latitude, BigDecimal longitude, BigDecimal accuracy, Instant recordedAt, Instant receivedAt) {
        lastLatitude = latitude;
        lastLongitude = longitude;
        lastAccuracy = accuracy;
        lastRecordedAt = recordedAt;
        lastReceivedAt = receivedAt;
        updatedAt = receivedAt;
    }

    public void setSharingPaused(boolean paused, Instant now) { sharingPaused = paused; updatedAt = now; }

    private void move(Status from, Status to, Instant now) {
        if (status != from) throw TripErrors.status(from.name(), status.name());
        status = to;
        updatedAt = now;
    }

    public boolean isCodeLocked() { return otpFailed >= otpMaxAttempts; }
    public boolean isCodeExpiredAt(Instant now) { return otpExpiresAt == null || !now.isBefore(otpExpiresAt); }
    public int codeAttemptsLeft() { return Math.max(otpMaxAttempts - otpFailed, 0); }
    public boolean isDone() { return status == Status.CONFIRMED; }

    public UUID getId() { return id; }
    public UUID getShipmentId() { return shipmentId; }
    public UUID getAssignmentId() { return assignmentId; }
    public UUID getDriverId() { return driverId; }
    public UUID getVehicleId() { return vehicleId; }
    public int getSlotNo() { return slotNo; }
    public Status getStatus() { return status; }
    public Instant getArrivedAt() { return arrivedAt; }
    public Instant getPickedUpAt() { return pickedUpAt; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getDeliveredAt() { return deliveredAt; }
    public Instant getConfirmedAt() { return confirmedAt; }
    public UUID getConfirmedBy() { return confirmedBy; }
    public String getConfirmNote() { return confirmNote; }
    public BigDecimal getLastLatitude() { return lastLatitude; }
    public BigDecimal getLastLongitude() { return lastLongitude; }
    public BigDecimal getLastAccuracy() { return lastAccuracy; }
    public Instant getLastRecordedAt() { return lastRecordedAt; }
    public Instant getLastReceivedAt() { return lastReceivedAt; }
    public boolean isSharingPaused() { return sharingPaused; }
    public String getOtpHash() { return otpHash; }
    public Instant getOtpExpiresAt() { return otpExpiresAt; }
    public int getOtpSendCount() { return otpSendCount; }
    public Instant getOtpLastSentAt() { return otpLastSentAt; }
}
