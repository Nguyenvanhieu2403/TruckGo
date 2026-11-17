package com.truckgo.payment;

/**
 * EARNING (+): the driver's share of a paid order after commission. CASH_COLLECTED (−): cash the driver kept on the
 * platform's behalf. PAYOUT (−): money sent to the driver. DEPOSIT (+): money the driver paid to the platform.
 * ADJUSTMENT (±): an admin correction with a reason.
 */
public enum WalletEntryType { EARNING, CASH_COLLECTED, PAYOUT, DEPOSIT, ADJUSTMENT }
