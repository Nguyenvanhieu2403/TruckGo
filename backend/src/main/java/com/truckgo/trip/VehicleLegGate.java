package com.truckgo.trip;

import com.truckgo.marketplace.AssignmentStatus;
import com.truckgo.marketplace.ShipmentAssignment;
import com.truckgo.marketplace.ShipmentAssignmentRepository;
import com.truckgo.shipment.Shipment;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

/**
 * Keeps one {@link VehicleLeg} per extra (non-lead) assignment of an order that was not released, and answers whether
 * the order may complete: with app.trip.confirm-every-vehicle (default true) every extra vehicle must be confirmed.
 */
@Component
public class VehicleLegGate {
    private final VehicleLegRepository legs;
    private final ShipmentAssignmentRepository assignments;
    private final Clock clock;
    private final boolean confirmEveryVehicle;

    public VehicleLegGate(VehicleLegRepository legs, ShipmentAssignmentRepository assignments, Clock clock,
                          @Value("${app.trip.confirm-every-vehicle:true}") boolean confirmEveryVehicle) {
        this.legs = legs;
        this.assignments = assignments;
        this.clock = clock;
        this.confirmEveryVehicle = confirmEveryVehicle;
    }

    @Transactional
    public List<VehicleLeg> ensure(Shipment shipment) {
        UUID lead = shipment.getAssignedDriverId();
        boolean created = false;
        for (ShipmentAssignment a : assignments.findByShipmentIdOrderByAssignedAtAsc(shipment.getId())) {
            if (a.getStatus() == AssignmentStatus.RELEASED || a.getDriverId().equals(lead) || legs.existsByAssignmentId(a.getId())) continue;
            legs.save(new VehicleLeg(shipment.getId(), a.getId(), a.getDriverId(), a.getVehicleId(), a.getSlotNo(), clock.instant()));
            created = true;
        }
        if (created) legs.flush();
        return current(shipment);
    }

    /** Legs of assignments that are still part of the order (a released driver's leg no longer counts). */
    List<VehicleLeg> current(Shipment shipment) {
        List<UUID> live = assignments.findByShipmentIdOrderByAssignedAtAsc(shipment.getId()).stream()
                .filter(a -> a.getStatus() != AssignmentStatus.RELEASED && !a.getDriverId().equals(shipment.getAssignedDriverId()))
                .map(ShipmentAssignment::getId).toList();
        return legs.findByShipmentIdOrderBySlotNoAsc(shipment.getId()).stream().filter(l -> live.contains(l.getAssignmentId())).toList();
    }

    /** Extra vehicles that still need the receiver's confirmation before the order can complete. */
    @Transactional
    public long pending(Shipment shipment) {
        if (!confirmEveryVehicle) return 0;
        return ensure(shipment).stream().filter(l -> !l.isDone()).count();
    }
}
