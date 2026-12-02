package com.truckgo.payment;

/**
 * CASH: paid to the lead driver at delivery. BANK_TRANSFER: paid to the platform's account and confirmed by an admin.
 * ONLINE: paid through the online payment gateway (VNPay), confirmed by the gateway's signed callback.
 */
public enum PaymentMethod { CASH, BANK_TRANSFER, ONLINE }
