package com.truckgo.payment;

import com.truckgo.admin.AdminAuditService;
import com.truckgo.common.exception.BusinessRuleException;
import com.truckgo.common.exception.ResourceNotFoundException;
import com.truckgo.notification.NotificationService;
import com.truckgo.notification.NotificationType;
import com.truckgo.shipment.Shipment;
import com.truckgo.shipment.ShipmentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Refunds to customers for paid orders. An admin records money already sent back (cash or bank transfer, with its
 * reference), or — for orders paid online — sends the refund through the same gateway (method ONLINE, Sprint 9). Rules:
 * <ul>
 *   <li>only PAID payments; the sum of refunds never exceeds the amount paid (checked under the payment row lock);</li>
 *   <li>an optional part of the refund is charged to the lead driver as a negative wallet ADJUSTMENT (e.g. goods damaged
 *   by the driver); the platform bears the rest;</li>
 *   <li>the customer is notified and the action is audited.</li>
 * </ul>
 */
@Service
public class RefundService {
    private static final Logger log = LoggerFactory.getLogger(RefundService.class);

    public record RefundView(UUID id, UUID paymentId, UUID shipmentId, BigDecimal amount, PaymentMethod method, String reference, String reason,
                             BigDecimal driverDeduction, UUID disputeId, Instant createdAt, String gateway, String gatewayStatus) {
        static RefundView from(PaymentRefund r) {
            return new RefundView(r.getId(), r.getPaymentId(), r.getShipmentId(), r.getAmount(), r.getMethod(), r.getReference(), r.getReason(),
                    r.getDriverDeduction(), r.getDisputeId(), r.getCreatedAt(), r.getGateway(), r.getGatewayStatus());
        }
    }

    public record RefundCommand(BigDecimal amount, PaymentMethod method, String reference, String reason, BigDecimal driverDeduction) { }

    private final ShipmentPaymentRepository payments;
    private final PaymentRefundRepository refunds;
    private final ShipmentRepository shipments;
    private final WalletEntryRepository ledger;
    private final NotificationService notifications;
    private final AdminAuditService audit;
    private final Clock clock;
    private com.truckgo.payment.online.OnlinePaymentService online;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setOnline(@org.springframework.context.annotation.Lazy com.truckgo.payment.online.OnlinePaymentService online) { this.online = online; }

    public RefundService(ShipmentPaymentRepository payments, PaymentRefundRepository refunds, ShipmentRepository shipments, WalletEntryRepository ledger,
                         NotificationService notifications, AdminAuditService audit, Clock clock) {
        this.payments = payments;
        this.refunds = refunds;
        this.shipments = shipments;
        this.ledger = ledger;
        this.notifications = notifications;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<RefundView> forPayment(UUID paymentId) {
        return refunds.findByPaymentIdOrderByCreatedAtAsc(paymentId).stream().map(RefundView::from).toList();
    }

    @Transactional(readOnly = true)
    public List<RefundView> forShipment(UUID shipmentId) {
        return payments.findByShipmentId(shipmentId).map(p -> forPayment(p.getId())).orElse(List.of());
    }

    @Transactional(readOnly = true)
    public BigDecimal refundedTotal(UUID paymentId) { return refunds.totalForPayment(paymentId); }

    @Transactional
    public RefundView refund(UUID adminId, UUID paymentId, RefundCommand command) { return refund(adminId, paymentId, command, null); }

    /** Joins the caller's transaction (dispute resolution) or starts one. */
    @Transactional(propagation = Propagation.REQUIRED)
    public RefundView refund(UUID adminId, UUID paymentId, RefundCommand command, UUID disputeId) {
        ShipmentPayment payment = payments.findByIdForUpdate(paymentId).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy thanh toán"));
        if (payment.getStatus() != PaymentStatus.PAID)
            throw new BusinessRuleException(HttpStatus.CONFLICT, "PAYMENT_NOT_PAID", "Chỉ hoàn tiền cho đơn đã thanh toán");
        BigDecimal amount = command.amount().setScale(0, RoundingMode.HALF_UP);
        BigDecimal deduction = command.driverDeduction() == null ? BigDecimal.ZERO : command.driverDeduction().setScale(0, RoundingMode.HALF_UP);
        if (amount.signum() <= 0) throw new BusinessRuleException(HttpStatus.UNPROCESSABLE_ENTITY, "REFUND_INVALID", "Số tiền hoàn phải lớn hơn 0");
        if (deduction.signum() < 0 || deduction.compareTo(amount) > 0)
            throw new BusinessRuleException(HttpStatus.UNPROCESSABLE_ENTITY, "REFUND_INVALID", "Phần trừ tài xế phải từ 0 đến số tiền hoàn");
        BigDecimal remaining = payment.getAmount().subtract(refunds.totalForPayment(paymentId));
        if (amount.compareTo(remaining) > 0)
            throw new BusinessRuleException(HttpStatus.UNPROCESSABLE_ENTITY, "REFUND_EXCEEDS_PAID", "Chỉ còn có thể hoàn tối đa " + vnd(remaining));
        Shipment shipment = shipments.findById(payment.getShipmentId()).orElseThrow();
        Instant now = clock.instant();
        String reference = clean(command.reference());
        com.truckgo.payment.online.OnlinePaymentService.GatewayRefund sent = null;
        if (command.method() == PaymentMethod.ONLINE) {
            if (online == null) throw new BusinessRuleException(HttpStatus.SERVICE_UNAVAILABLE, "ONLINE_PAYMENT_DISABLED", "Thanh toán trực tuyến chưa được bật");
            // Money moves here: every check above has passed; a refused call throws and nothing is recorded.
            sent = online.refund(payment, amount, payment.getAmount().subtract(remaining), command.reason().trim(), adminId.toString().substring(0, 8));
            reference = sent.provider() + " " + sent.refundId();
        }
        PaymentRefund row = new PaymentRefund(paymentId, payment.getShipmentId(), amount, command.method(), reference,
                command.reason().trim(), deduction, disputeId, adminId, now);
        if (sent != null) row.viaGateway(sent.provider(), sent.refundId(), sent.status());
        PaymentRefund refund = refunds.saveAndFlush(row);
        if (deduction.signum() > 0) {
            if (shipment.getAssignedDriverId() == null)
                throw new BusinessRuleException(HttpStatus.CONFLICT, "REFUND_NO_DRIVER", "Đơn không có tài xế để trừ tiền");
            ledger.save(new WalletEntry(shipment.getAssignedDriverId(), WalletEntryType.ADJUSTMENT, deduction.negate(), null, null,
                    "Trừ do hoàn tiền đơn " + shipment.getShipmentCode() + ": " + command.reason().trim(), adminId, now));
        }
        notifications.notify(payment.getCustomerId(), NotificationType.REFUND_ISSUED, "Hoàn tiền đơn " + shipment.getShipmentCode(),
                "TruckGo đã hoàn " + vnd(amount) + " cho đơn " + shipment.getShipmentCode() + " (" + (command.method() == PaymentMethod.CASH ? "tiền mặt" : command.method() == PaymentMethod.ONLINE ? "về ví/thẻ đã thanh toán" : "chuyển khoản")
                        + (reference == null ? "" : ", mã " + reference) + "). Lý do: " + command.reason().trim(),
                "SHIPMENT", shipment.getId());
        audit.record(adminId, "PAYMENT_REFUNDED", "PAYMENT", paymentId, shipment.getShipmentCode() + " " + amount + " deduction=" + deduction);
        log.info("Refund recorded payment={} amount={} deduction={}", paymentId, amount, deduction);
        return RefundView.from(refund);
    }

    static String vnd(BigDecimal amount) { return NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(amount) + " ₫"; }

    private static String clean(String v) { return v == null || v.isBlank() ? null : v.trim(); }
}
