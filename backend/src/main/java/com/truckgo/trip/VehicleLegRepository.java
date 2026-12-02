package com.truckgo.trip;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface VehicleLegRepository extends JpaRepository<VehicleLeg, UUID> {
    List<VehicleLeg> findByShipmentIdOrderBySlotNoAsc(UUID shipmentId);
    Optional<VehicleLeg> findFirstByShipmentIdAndDriverIdOrderByCreatedAtDesc(UUID shipmentId, UUID driverId);
    boolean existsByAssignmentId(UUID assignmentId);
    Page<VehicleLeg> findByDriverIdAndStatusIn(UUID driverId, Collection<VehicleLeg.Status> statuses, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from VehicleLeg l where l.id = :id")
    Optional<VehicleLeg> findByIdForUpdate(@Param("id") UUID id);

    /** Assignments whose extra vehicle has not delivered yet: they stay ACTIVE (schedule blocked) when the lead delivers. */
    @Query("select l.assignmentId from VehicleLeg l where l.shipmentId = :shipmentId and l.status not in ('DELIVERED', 'CONFIRMED')")
    List<UUID> undeliveredAssignments(@Param("shipmentId") UUID shipmentId);
}
