package com.truckgo.rating;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DriverRatingRepository extends JpaRepository<DriverRating, UUID> {
    List<DriverRating> findByShipmentId(UUID shipmentId);

    Optional<DriverRating> findByShipmentIdAndDriverId(UUID shipmentId, UUID driverId);

    Page<DriverRating> findByDriverIdOrderByCreatedAtDesc(UUID driverId, Pageable pageable);

    Page<DriverRating> findByDriverIdAndHiddenFalseOrderByCreatedAtDesc(UUID driverId, Pageable pageable);

    Page<DriverRating> findAllByOrderByCreatedAtDesc(Pageable pageable);

    Page<DriverRating> findByStarsLessThanEqualOrderByCreatedAtDesc(int stars, Pageable pageable);

    @Query("select new com.truckgo.rating.RatingSummary(r.driverId, count(r), avg(r.stars)) from DriverRating r where r.driverId in :ids and r.hidden = false group by r.driverId")
    List<RatingSummary> summaries(@Param("ids") Collection<UUID> driverIds);
}
