package com.truckgo.invoice;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface EInvoiceRepository extends JpaRepository<EInvoice, UUID> {
    @Query("select i from EInvoice i where i.paymentId = :paymentId and i.status <> com.truckgo.invoice.EInvoice.Status.CANCELLED")
    Optional<EInvoice> findLive(@Param("paymentId") UUID paymentId);

    Optional<EInvoice> findFirstByShipmentIdOrderByCreatedAtDesc(UUID shipmentId);

    Page<EInvoice> findByStatus(EInvoice.Status status, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from EInvoice i where i.id = :id")
    Optional<EInvoice> findByIdForUpdate(@Param("id") UUID id);
}
