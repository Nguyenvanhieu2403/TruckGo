package com.truckgo.trip;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.UUID;

public interface VehicleLegLocationRepository extends JpaRepository<VehicleLegLocation, UUID> {
    Page<VehicleLegLocation> findByLegIdOrderByRecordedAtAsc(UUID legId, Pageable pageable);

    @Modifying
    @Query(value = "DELETE FROM vehicle_leg_locations WHERE received_at < :before", nativeQuery = true)
    int deleteReceivedBefore(@Param("before") Instant before);
}
