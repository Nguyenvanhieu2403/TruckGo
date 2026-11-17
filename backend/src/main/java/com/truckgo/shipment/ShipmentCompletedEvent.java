package com.truckgo.shipment;

import java.util.UUID;

/** Published inside the transaction that marks an order COMPLETED; the payment module opens the order's payment. */
public record ShipmentCompletedEvent(UUID shipmentId) { }
