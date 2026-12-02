package com.truckgo.dispute;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface DisputeRepository extends JpaRepository<Dispute, UUID> {
    List<Dispute> findByShipmentIdOrderByCreatedAtDesc(UUID shipmentId);

    Page<Dispute> findByStatusInOrderByCreatedAtAsc(Collection<Dispute.Status> statuses, Pageable pageable);

    Page<Dispute> findAllByOrderByCreatedAtDesc(Pageable pageable);

    boolean existsByShipmentIdAndStatusIn(UUID shipmentId, Collection<Dispute.Status> statuses);

    @Modifying
    @Query(value = "INSERT INTO dispute_attachments (dispute_id, attachment_id) VALUES (:dispute, :attachment)", nativeQuery = true)
    void linkAttachment(@Param("dispute") UUID disputeId, @Param("attachment") UUID attachmentId);

    @Query(value = "SELECT attachment_id FROM dispute_attachments WHERE dispute_id = :dispute", nativeQuery = true)
    List<UUID> attachmentIds(@Param("dispute") UUID disputeId);
}
