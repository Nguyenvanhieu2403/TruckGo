package com.truckgo.shipment;

import java.util.UUID;

/** actorId: who cancelled (the customer, or an admin for orders already on the road). */
public record ShipmentCancelledEvent(UUID shipmentId, UUID customerId, String shipmentCode, String reason, UUID actorId) {
    public ShipmentCancelledEvent(UUID shipmentId, UUID customerId, String shipmentCode, String reason) {
        this(shipmentId, customerId, shipmentCode, reason, customerId);
    }
}
