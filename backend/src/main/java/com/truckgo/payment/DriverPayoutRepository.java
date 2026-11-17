package com.truckgo.payment;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

public interface DriverPayoutRepository extends JpaRepository<DriverPayout, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from DriverPayout p where p.id = :id")
    Optional<DriverPayout> findByIdForUpdate(@Param("id") UUID id);

    Page<DriverPayout> findByDriverIdOrderByRequestedAtDesc(UUID driverId, Pageable pageable);

    Page<DriverPayout> findByStatusOrderByRequestedAtAsc(PayoutStatus status, Pageable pageable);

    Page<DriverPayout> findAllByOrderByRequestedAtDesc(Pageable pageable);

    @Query("select coalesce(sum(p.amount), 0) from DriverPayout p where p.driverId = :driverId and p.status = com.truckgo.payment.PayoutStatus.REQUESTED")
    BigDecimal requestedTotal(@Param("driverId") UUID driverId);
}
