package com.truckgo.payment;

import java.util.UUID;

/** Published inside the transaction that marks a payment PAID (any method). */
public record PaymentSettledEvent(UUID paymentId, UUID shipmentId, UUID customerId) { }
