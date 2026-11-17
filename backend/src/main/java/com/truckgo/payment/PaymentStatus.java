package com.truckgo.payment;

/** PENDING: nothing paid yet. AWAITING_CONFIRMATION: the customer reported a bank transfer the admin has not confirmed. */
public enum PaymentStatus { PENDING, AWAITING_CONFIRMATION, PAID }
