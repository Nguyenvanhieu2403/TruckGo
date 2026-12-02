package com.truckgo.rating;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CustomerRatingRepository extends JpaRepository<CustomerRating, UUID> {
    Optional<CustomerRating> findByShipmentIdAndDriverId(UUID shipmentId, UUID driverId);

    /** [count, average] of visible ratings of a customer. */
    @Query("select count(r), avg(r.stars) from CustomerRating r where r.customerId = :customerId and r.hidden = false")
    List<Object[]> summary(@Param("customerId") UUID customerId);
}
