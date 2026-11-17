package com.truckgo.payment;

/** Stable error codes returned as {@code data.code}. */
public final class PaymentErrors {
    public static final String PAYMENT_ALREADY_PAID = "PAYMENT_ALREADY_PAID";
    public static final String PAYMENT_NOT_AWAITING = "PAYMENT_NOT_AWAITING_CONFIRMATION";
    public static final String PAYMENT_AWAITING_CONFIRMATION = "PAYMENT_AWAITING_CONFIRMATION";
    public static final String NOT_LEAD_DRIVER = "NOT_LEAD_DRIVER";
    public static final String INSUFFICIENT_BALANCE = "INSUFFICIENT_BALANCE";
    public static final String PAYOUT_BELOW_MINIMUM = "PAYOUT_BELOW_MINIMUM";
    public static final String PAYOUT_ALREADY_REQUESTED = "PAYOUT_ALREADY_REQUESTED";
    public static final String PAYOUT_NOT_REQUESTED = "PAYOUT_NOT_REQUESTED";

    private PaymentErrors() { }
}
