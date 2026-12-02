package com.truckgo.chat;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** One chat message on an order. Messages are never edited or deleted. */
@Entity
@Table(name = "shipment_messages")
public class ShipmentMessage {
    @Id private UUID id;
    @Column(name = "shipment_id", nullable = false, updatable = false) private UUID shipmentId;
    @Column(name = "sender_user_id", nullable = false, updatable = false) private UUID senderUserId;
    @Column(name = "sender_role", nullable = false, updatable = false) private String senderRole;
    @Column(nullable = false, updatable = false) private String body;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @Column(name = "attachment_id", updatable = false) private UUID attachmentId;

    protected ShipmentMessage() { }

    public ShipmentMessage(UUID shipmentId, UUID senderUserId, String senderRole, String body, Instant createdAt, UUID attachmentId) {
        this(shipmentId, senderUserId, senderRole, body, createdAt);
        this.attachmentId = attachmentId;
    }

    public UUID getAttachmentId() { return attachmentId; }

    public ShipmentMessage(UUID shipmentId, UUID senderUserId, String senderRole, String body, Instant createdAt) {
        this.id = UUID.randomUUID();
        this.shipmentId = shipmentId;
        this.senderUserId = senderUserId;
        this.senderRole = senderRole;
        this.body = body;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getShipmentId() { return shipmentId; }
    public UUID getSenderUserId() { return senderUserId; }
    public String getSenderRole() { return senderRole; }
    public String getBody() { return body; }
    public Instant getCreatedAt() { return createdAt; }
}
