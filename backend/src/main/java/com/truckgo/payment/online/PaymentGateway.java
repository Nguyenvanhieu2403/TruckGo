package com.truckgo.payment.online;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

/**
 * One online payment provider (VNPay, MoMo, ZaloPay). Implementations only talk to the provider: they build the
 * checkout, verify the provider's signed answers and call its refund API. Bookkeeping (attempt rows, settling the
 * payment, recording refunds) stays in {@link OnlinePaymentService} and {@code RefundService}.
 */
public interface PaymentGateway {
    record Checkout(String txnRef, BigDecimal amount, String orderInfo, String clientIp, Instant now) { }

    /** A verified (or rejected) provider answer. amount is in đồng. */
    record Callback(boolean valid, String txnRef, BigDecimal amount, boolean success, String providerTxnNo, String responseCode, String bankCode) {
        static Callback invalid() { return new Callback(false, null, null, false, null, null, null); }
    }

    record RefundRequest(PaymentTransaction txn, BigDecimal amount, boolean full, String reason, String refundRef, String actor, Instant now) { }

    /** accepted: the provider took the refund (done or processing); status is the provider's own wording/code. */
    record RefundResult(boolean accepted, String refundId, String status, String message) { }

    String code();

    String label();

    boolean enabled();

    /** Longest merchant reference the provider accepts. */
    default int maxTxnRefLength() { return 34; }

    /** Provider-specific reference format (ZaloPay needs a yyMMdd_ prefix); default: the order code plus random digits. */
    default String txnRef(String base, Instant now) { return base; }

    String checkoutUrl(Checkout checkout);

    Callback verify(Map<String, String> params);

    RefundResult refund(RefundRequest request);
}
