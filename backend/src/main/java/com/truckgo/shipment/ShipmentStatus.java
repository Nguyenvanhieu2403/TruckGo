package com.truckgo.shipment;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Full shipment lifecycle. Sprint 3 only performs DRAFT -> PUBLISHED and DRAFT/PUBLISHED -> CANCELLED; the other
 * states are defined now so later sprints share one model. Every change goes through {@link #canTransitionTo}.
 */
public enum ShipmentStatus {
    DRAFT, PUBLISHED, ASSIGNED, DRIVER_ARRIVED, PICKED_UP, IN_TRANSIT,
    /** The driver could not hand the goods over at the last stop; the customer (or an admin) decides: retry or return. */
    DELIVERY_FAILED,
    /** The goods are being brought back to the pickup address. */
    RETURNING,
    /** The goods are back with the sender; the trip is over (payment is due as for a completed order). */
    RETURNED,
    DELIVERED, COMPLETED, CANCELLED, EXPIRED;

    private static final Map<ShipmentStatus, Set<ShipmentStatus>> TRANSITIONS = Map.ofEntries(
            Map.entry(DRAFT, EnumSet.of(PUBLISHED, CANCELLED)),
            Map.entry(PUBLISHED, EnumSet.of(ASSIGNED, CANCELLED, EXPIRED)),
            // back to PUBLISHED when the assigned driver is removed before the trip starts (marketplace)
            Map.entry(ASSIGNED, EnumSet.of(DRIVER_ARRIVED, CANCELLED, PUBLISHED)),
            Map.entry(DRIVER_ARRIVED, EnumSet.of(PICKED_UP, CANCELLED)),
            // cancelling once the goods are loaded is an admin decision (Sprint 8)
            Map.entry(PICKED_UP, EnumSet.of(IN_TRANSIT, CANCELLED)),
            Map.entry(IN_TRANSIT, EnumSet.of(DELIVERED, DELIVERY_FAILED, CANCELLED)),
            Map.entry(DELIVERY_FAILED, EnumSet.of(IN_TRANSIT, RETURNING, CANCELLED)),
            Map.entry(RETURNING, EnumSet.of(RETURNED, CANCELLED)),
            Map.entry(RETURNED, EnumSet.noneOf(ShipmentStatus.class)),
            Map.entry(DELIVERED, EnumSet.of(COMPLETED)),
            Map.entry(COMPLETED, EnumSet.noneOf(ShipmentStatus.class)),
            Map.entry(CANCELLED, EnumSet.noneOf(ShipmentStatus.class)),
            Map.entry(EXPIRED, EnumSet.noneOf(ShipmentStatus.class)));

    /** Statuses in which a driver is on the road with the order (handover and admin cancellation apply). */
    public static final Set<ShipmentStatus> TRIP_IN_PROGRESS = EnumSet.of(DRIVER_ARRIVED, PICKED_UP, IN_TRANSIT, DELIVERY_FAILED, RETURNING);

    public boolean canTransitionTo(ShipmentStatus target) { return TRANSITIONS.get(this).contains(target); }

    /**
     * A customer may cancel until the trip starts: drafts, open orders and assigned orders whose driver has not arrived
     * yet (the assigned drivers are released and told).
     */
    public boolean isCancellableByCustomer() { return this == DRAFT || this == PUBLISHED || this == ASSIGNED; }

    public boolean isTripInProgress() { return TRIP_IN_PROGRESS.contains(this); }

    public boolean isEditable() { return this == DRAFT; }
}
