package com.truckgo.payment.online;

import com.truckgo.common.exception.BusinessRuleException;
import com.truckgo.common.exception.ResourceNotFoundException;
import com.truckgo.payment.PaymentService;
import com.truckgo.payment.PaymentStatus;
import com.truckgo.payment.ShipmentPayment;
import com.truckgo.payment.ShipmentPaymentRepository;
import com.truckgo.shipment.Shipment;
import com.truckgo.shipment.ShipmentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Online payment through VNPay, MoMo and ZaloPay (each enabled by configuration, sandbox or production).
 * <ul>
 *   <li>{@link #start} records a PENDING attempt and returns the gateway URL to redirect the customer to.</li>
 *   <li>{@link #handle} processes the gateway's answer (server notification, or the browser return as a fallback when
 *   the notification cannot reach this server, e.g. locally): signature, merchant, reference and amount are verified; the
 *   outcome is applied once (row lock on the attempt; the payment settles idempotently).</li>
 *   <li>{@link #refund} sends money back through the gateway the order was paid with.</li>
 *   <li>Card and wallet data never touch TruckGo; only the gateways' references are stored.</li>
 * </ul>
 */
@Service
public class OnlinePaymentService {
    private static final Logger log = LoggerFactory.getLogger(OnlinePaymentService.class);

    public record StartResult(String redirectUrl, String txnRef, String provider) { }
    /** code/message follow VNPay's IPN contract ("00" confirmed, "01" not found, "02" already processed, "04" bad amount, "97" bad signature). */
    public record Outcome(String code, String message, boolean paid, UUID shipmentId) { }
    public record Option(String code, String label) { }
    public record Availability(boolean enabled, String provider, List<Option> providers) { }
    public record GatewayRefund(String provider, String refundId, String status, String message) { }

    private final List<PaymentGateway> gateways;
    private final PaymentTransactionRepository transactions;
    private final ShipmentPaymentRepository payments;
    private final ShipmentRepository shipments;
    private final PaymentService paymentService;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public OnlinePaymentService(List<PaymentGateway> gateways, PaymentTransactionRepository transactions, ShipmentPaymentRepository payments,
                                ShipmentRepository shipments, PaymentService paymentService, Clock clock) {
        this.gateways = gateways.stream().sorted(java.util.Comparator.comparingInt(g -> List.of("VNPAY", "MOMO", "ZALOPAY").indexOf(g.code()))).toList();
        this.transactions = transactions;
        this.payments = payments;
        this.shipments = shipments;
        this.paymentService = paymentService;
        this.clock = clock;
    }

    public Availability availability() {
        List<Option> on = gateways.stream().filter(PaymentGateway::enabled).map(g -> new Option(g.code(), g.label())).toList();
        return new Availability(!on.isEmpty(), on.isEmpty() ? null : on.getFirst().code(), on);
    }

    @Transactional
    public StartResult start(UUID customerId, UUID shipmentId, String clientIp) { return start(customerId, shipmentId, clientIp, null); }

    @Transactional
    public StartResult start(UUID customerId, UUID shipmentId, String clientIp, String provider) {
        PaymentGateway gateway = provider == null || provider.isBlank()
                ? gateways.stream().filter(PaymentGateway::enabled).findFirst().orElse(null)
                : gateways.stream().filter(g -> g.code().equalsIgnoreCase(provider.trim()) && g.enabled()).findFirst().orElse(null);
        if (gateway == null)
            throw new BusinessRuleException(HttpStatus.SERVICE_UNAVAILABLE, "ONLINE_PAYMENT_DISABLED", "Cổng thanh toán trực tuyến này chưa được bật");
        Shipment shipment = shipments.findById(shipmentId).filter(s -> s.isOwnedBy(customerId)).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn hàng"));
        ShipmentPayment payment = payments.findByShipmentIdForUpdate(shipmentId).orElseThrow(() -> new ResourceNotFoundException("Đơn chưa có khoản thanh toán"));
        if (payment.getStatus() != PaymentStatus.PENDING)
            throw BusinessRuleException.conflict("PAYMENT_NOT_PENDING", payment.getStatus() == PaymentStatus.PAID ? "Đơn đã được thanh toán" : "Đang chờ xác nhận chuyển khoản");
        Instant now = clock.instant();
        String base = shipment.getShipmentCode().replaceAll("[^A-Za-z0-9]", "") + now.getEpochSecond() % 1_000_000 + String.format("%04d", random.nextInt(10_000));
        String txnRef = gateway.txnRef(base, now);
        if (txnRef.length() > gateway.maxTxnRefLength()) txnRef = txnRef.substring(txnRef.length() - gateway.maxTxnRefLength());
        transactions.save(new PaymentTransaction(payment.getId(), gateway.code(), txnRef, payment.getAmount(), now));
        String url;
        try {
            url = gateway.checkoutUrl(new PaymentGateway.Checkout(txnRef, payment.getAmount(), "Thanh toan don " + shipment.getShipmentCode(), clientIp, now));
        } catch (RestClientException ex) {
            log.warn("{} checkout failed: {}", gateway.code(), ex.getClass().getSimpleName());
            throw new BusinessRuleException(HttpStatus.BAD_GATEWAY, "PAYMENT_GATEWAY_ERROR", "Không kết nối được cổng " + gateway.label() + ", vui lòng thử lại");
        }
        log.info("Online payment started payment={} provider={} txnRef={}", payment.getId(), gateway.code(), txnRef);
        return new StartResult(url, txnRef, gateway.code());
    }

    /** VNPay answers (kept for the existing IPN/return endpoints). */
    @Transactional
    public Outcome handle(Map<String, String> params) { return handle("VNPAY", params); }

    @Transactional
    public Outcome handle(String provider, Map<String, String> params) {
        PaymentGateway gateway = gateways.stream().filter(g -> g.code().equalsIgnoreCase(provider)).findFirst().orElse(null);
        if (gateway == null) return new Outcome("97", "Unknown gateway", false, null);
        PaymentGateway.Callback cb = gateway.verify(params);
        if (!cb.valid()) return new Outcome("97", "Invalid signature", false, null);
        PaymentTransaction txn = transactions.findForUpdate(gateway.code(), cb.txnRef() == null ? "" : cb.txnRef()).orElse(null);
        if (txn == null) return new Outcome("01", "Order not found", false, null);
        UUID shipmentId = payments.findById(txn.getPaymentId()).map(ShipmentPayment::getShipmentId).orElse(null);
        if (cb.amount() == null || cb.amount().compareTo(txn.getAmount()) != 0) return new Outcome("04", "Invalid amount", false, shipmentId);
        if (txn.getStatus() != PaymentTransaction.Status.PENDING) {
            // The browser return may have been applied first without the provider's transaction number (ZaloPay): keep it now.
            if (txn.getProviderTxnNo() == null && cb.providerTxnNo() != null) txn.rememberProviderTxnNo(cb.providerTxnNo(), clock.instant());
            return new Outcome("02", "Order already confirmed", txn.getStatus() == PaymentTransaction.Status.SUCCEEDED, shipmentId);
        }
        txn.complete(cb.success(), cb.providerTxnNo(), cb.responseCode(), cb.bankCode(), clock.instant());
        transactions.flush();
        if (cb.success()) paymentService.markPaidOnline(txn.getPaymentId(), gateway.code() + " " + (cb.providerTxnNo() == null ? txn.getTxnRef() : cb.providerTxnNo()));
        log.info("Online payment result provider={} txnRef={} success={} code={}", gateway.code(), txn.getTxnRef(), cb.success(), cb.responseCode());
        return new Outcome("00", "Confirm Success", cb.success(), shipmentId);
    }

    /**
     * Sends a refund through the gateway that took the payment. Throws when the payment was not paid online, the gateway
     * is switched off, or the gateway refuses; nothing is recorded in that case.
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public GatewayRefund refund(ShipmentPayment payment, BigDecimal amount, BigDecimal alreadyRefunded, String reason, String actor) {
        PaymentTransaction txn = transactions.findFirstByPaymentIdAndStatus(payment.getId(), PaymentTransaction.Status.SUCCEEDED)
                .orElseThrow(() -> BusinessRuleException.conflict("REFUND_NOT_ONLINE", "Đơn không được thanh toán trực tuyến, hãy hoàn bằng chuyển khoản hoặc tiền mặt"));
        PaymentGateway gateway = gateways.stream().filter(g -> g.code().equals(txn.getProvider()) && g.enabled()).findFirst()
                .orElseThrow(() -> new BusinessRuleException(HttpStatus.SERVICE_UNAVAILABLE, "ONLINE_PAYMENT_DISABLED", "Cổng " + txn.getProvider() + " đang tắt"));
        Instant now = clock.instant();
        String refundRef = "RF" + txn.getTxnRef().replaceAll("[^A-Za-z0-9]", "") + String.format("%04d", random.nextInt(10_000));
        if (refundRef.length() > 40) refundRef = refundRef.substring(refundRef.length() - 40);
        boolean full = alreadyRefunded.signum() == 0 && amount.compareTo(payment.getAmount()) == 0;
        PaymentGateway.RefundResult result;
        try {
            result = gateway.refund(new PaymentGateway.RefundRequest(txn, amount, full, reason, refundRef, actor, now));
        } catch (RestClientException | NumberFormatException ex) {
            log.warn("{} refund call failed payment={}: {}", gateway.code(), payment.getId(), ex.getClass().getSimpleName());
            throw new BusinessRuleException(HttpStatus.BAD_GATEWAY, "REFUND_GATEWAY_FAILED", "Không gọi được API hoàn tiền của " + gateway.code() + ", chưa hoàn tiền");
        }
        if (!result.accepted())
            throw new BusinessRuleException(HttpStatus.BAD_GATEWAY, "REFUND_GATEWAY_FAILED", gateway.code() + " từ chối hoàn tiền: "
                    + (result.message() == null ? result.status() : result.message()));
        log.info("Gateway refund accepted provider={} payment={} amount={} refundId={} status={}", gateway.code(), payment.getId(), amount, result.refundId(), result.status());
        return new GatewayRefund(gateway.code(), result.refundId() == null ? refundRef : result.refundId(), result.status(), result.message());
    }
}
