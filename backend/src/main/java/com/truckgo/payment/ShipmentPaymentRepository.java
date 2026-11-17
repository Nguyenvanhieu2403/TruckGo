package com.truckgo.payment;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface ShipmentPaymentRepository extends JpaRepository<ShipmentPayment, UUID> {
    Optional<ShipmentPayment> findByShipmentId(UUID shipmentId);

    boolean existsByShipmentId(UUID shipmentId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from ShipmentPayment p where p.shipmentId = :shipmentId")
    Optional<ShipmentPayment> findByShipmentIdForUpdate(@Param("shipmentId") UUID shipmentId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from ShipmentPayment p where p.id = :id")
    Optional<ShipmentPayment> findByIdForUpdate(@Param("id") UUID id);

    Page<ShipmentPayment> findByStatusOrderByCreatedAtAsc(PaymentStatus status, Pageable pageable);

    Page<ShipmentPayment> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
