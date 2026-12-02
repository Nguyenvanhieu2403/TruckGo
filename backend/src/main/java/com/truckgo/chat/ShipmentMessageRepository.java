package com.truckgo.chat;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface ShipmentMessageRepository extends JpaRepository<ShipmentMessage, UUID> {
    @Query("select m from ShipmentMessage m where m.shipmentId = :shipmentId order by m.createdAt desc, m.id desc")
    List<ShipmentMessage> latest(@Param("shipmentId") UUID shipmentId, Pageable pageable);

    long countBySenderUserIdAndCreatedAtAfter(UUID senderUserId, Instant after);

    /** Messages from other people the user has not read yet (all of them when the user never opened the chat). */
    @Query("select count(m) from ShipmentMessage m where m.shipmentId = :shipmentId and m.senderUserId <> :userId and m.createdAt > :since")
    long countFromOthersSince(@Param("shipmentId") UUID shipmentId, @Param("userId") UUID userId, @Param("since") Instant since);

    boolean existsByShipmentIdAndAttachmentId(UUID shipmentId, UUID attachmentId);
}
