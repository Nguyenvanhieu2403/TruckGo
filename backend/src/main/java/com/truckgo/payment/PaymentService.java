package com.truckgo.payment;

import com.truckgo.admin.AdminAuditService;
import com.truckgo.common.exception.BusinessRuleException;
import com.truckgo.common.exception.ResourceNotFoundException;
import com.truckgo.common.response.PageResponse;
import com.truckgo.driver.DriverProfile;
import com.truckgo.driver.DriverProfileRepository;
import com.truckgo.marketplace.AssignmentStatus;
import com.truckgo.marketplace.ShipmentAssignment;
import com.truckgo.marketplace.ShipmentAssignmentRepository;
import com.truckgo.notification.NotificationService;
import com.truckgo.notification.NotificationType;
import com.truckgo.payment.dto.PaymentDtos.AdminPaymentView;
import com.truckgo.payment.dto.PaymentDtos.BankInfo;
import com.truckgo.payment.dto.PaymentDtos.DriverPaymentView;
import com.truckgo.payment.dto.PaymentDtos.PaymentView;
import com.truckgo.shipment.Shipment;
import com.truckgo.shipment.ShipmentCompletedEvent;
import com.truckgo.shipment.ShipmentRepository;
import com.truckgo.user.User;
import com.truckgo.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Payment of completed orders. A payment is opened when the customer confirms receipt; it is settled either in cash
 * (the lead driver confirms, or an admin records it) or by bank transfer (the customer reports it, an admin confirms).
 * Settling books the drivers' ledgers exactly once: the payment row is locked and only PENDING/AWAITING rows move to PAID,
 * and the ledger has a unique index per driver, order and entry type.
 */
@Service
public class PaymentService {
    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final ShipmentPaymentRepository payments;
    private final WalletEntryRepository ledger;
    private final ShipmentRepository shipments;
    private final ShipmentAssignmentRepository assignments;
    private final DriverProfileRepository drivers;
    private final UserRepository users;
    private final NotificationService notifications;
    private final AdminAuditService audit;
    private final FinanceProperties properties;
    private final Clock clock;
    private PaymentRefundRepository refunds;
    private CommissionPolicy commissionPolicy;
    private org.springframework.context.ApplicationEventPublisher publisher;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setPublisher(org.springframework.context.ApplicationEventPublisher publisher) { this.publisher = publisher; }
    private com.truckgo.vehicle.VehicleRepository vehicles;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setCommissionPolicy(CommissionPolicy commissionPolicy) { this.commissionPolicy = commissionPolicy; }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setVehicles(com.truckgo.vehicle.VehicleRepository vehicles) { this.vehicles = vehicles; }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setRefunds(PaymentRefundRepository refunds) { this.refunds = refunds; }

    private BigDecimal refunded(ShipmentPayment p) { return refunds == null ? BigDecimal.ZERO : refunds.totalForPayment(p.getId()); }

    public PaymentService(ShipmentPaymentRepository payments, WalletEntryRepository ledger, ShipmentRepository shipments, ShipmentAssignmentRepository assignments,
                          DriverProfileRepository drivers, UserRepository users, NotificationService notifications, AdminAuditService audit,
                          FinanceProperties properties, Clock clock) {
        this.payments = payments;
        this.ledger = ledger;
        this.shipments = shipments;
        this.assignments = assignments;
        this.drivers = drivers;
        this.users = users;
        this.notifications = notifications;
        this.audit = audit;
        this.properties = properties;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ opening

    /** Runs inside the transaction that completes the order, so the order and its payment commit together. */
    @EventListener
    public void onCompleted(ShipmentCompletedEvent event) {
        open(event.shipmentId());
    }

    @Transactional
    public Optional<ShipmentPayment> open(UUID shipmentId) {
        if (payments.existsByShipmentId(shipmentId)) return payments.findByShipmentId(shipmentId);
        Shipment shipment = shipments.findById(shipmentId).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn vận chuyển"));
        BigDecimal price = shipment.getFinalPrice() != null ? shipment.getFinalPrice() : shipment.getEstimatedPrice();
        if (price == null) {
            log.warn("Completed shipment {} has no agreed price; no payment opened", shipmentId);
            return Optional.empty();
        }
        CommissionPolicy.Resolved commission = commissionPolicy != null ? commissionPolicy.resolve(shipment) : new CommissionPolicy.Resolved(properties.commissionRate(), null);
        FinanceProperties.SplitMode mode = shipment.getVehicleCount() > 1 ? properties.splitMode() : FinanceProperties.SplitMode.EQUAL;
        ShipmentPayment payment = payments.saveAndFlush(new ShipmentPayment(shipmentId, shipment.getCustomerId(), price, commission, mode, clock.instant()));
        notifications.notify(shipment.getCustomerId(), NotificationType.PAYMENT_DUE, "Thanh toán đơn " + shipment.getShipmentCode(),
                "Đơn " + shipment.getShipmentCode() + " đã hoàn thành. Số tiền cần thanh toán: " + vnd(payment.getAmount())
                        + ". Bạn có thể trả tiền mặt cho tài xế hoặc chuyển khoản.", "SHIPMENT", shipmentId, "PAYMENT_DUE:" + payment.getId());
        log.info("Payment opened payment={} shipment={} amount={}", payment.getId(), shipmentId, payment.getAmount());
        return Optional.of(payment);
    }

    // ------------------------------------------------------------------ customer

    @Transactional(readOnly = true)
    public PaymentView customerView(UUID customerId, UUID shipmentId) {
        Shipment shipment = ownedShipment(customerId, shipmentId);
        ShipmentPayment payment = payments.findByShipmentId(shipmentId).orElseThrow(PaymentService::noPayment);
        return customerView(payment, shipment);
    }

    @Transactional
    public PaymentView reportTransfer(UUID customerId, UUID shipmentId, String reference) {
        Shipment shipment = ownedShipment(customerId, shipmentId);
        ShipmentPayment payment = payments.findByShipmentIdForUpdate(shipmentId).orElseThrow(PaymentService::noPayment);
        if (payment.getStatus() == PaymentStatus.PAID) throw alreadyPaid();
        if (payment.getStatus() == PaymentStatus.AWAITING_CONFIRMATION)
            throw BusinessRuleException.conflict(PaymentErrors.PAYMENT_AWAITING_CONFIRMATION, "Đã ghi nhận chuyển khoản, đang chờ xác nhận");
        payment.reportTransfer(reference.trim(), clock.instant());
        payments.flush();
        log.info("Bank transfer reported payment={} shipment={}", payment.getId(), shipmentId);
        return customerView(payment, shipment);
    }

    // ------------------------------------------------------------------ driver

    @Transactional(readOnly = true)
    public DriverPaymentView driverView(UUID driverUserId, UUID shipmentId) {
        DriverProfile driver = driverOf(driverUserId);
        Shipment shipment = shipments.findById(shipmentId).orElseThrow(PaymentService::noPayment);
        List<UUID> carriers = carriers(shipment);
        if (!carriers.contains(driver.getId())) throw noPayment();
        ShipmentPayment payment = payments.findByShipmentId(shipmentId).orElseThrow(PaymentService::noPayment);
        return driverView(payment, shipment, driver.getId(), carriers);
    }

    /** The lead driver confirms they received the full amount in cash. */
    @Transactional
    public DriverPaymentView confirmCash(UUID driverUserId, UUID shipmentId) {
        DriverProfile driver = driverOf(driverUserId);
        Shipment shipment = shipments.findById(shipmentId).orElseThrow(PaymentService::noPayment);
        List<UUID> carriers = carriers(shipment);
        if (!carriers.contains(driver.getId())) throw noPayment();
        if (!driver.getId().equals(shipment.getAssignedDriverId()))
            throw new BusinessRuleException(HttpStatus.FORBIDDEN, PaymentErrors.NOT_LEAD_DRIVER, "Chỉ tài xế chính của đơn mới xác nhận thu tiền mặt");
        ShipmentPayment payment = payments.findByShipmentIdForUpdate(shipmentId).orElseThrow(PaymentService::noPayment);
        requireCashable(payment);
        payment.paidInCash(driver.getId(), driverUserId, clock.instant());
        settle(payment, shipment, carriers, driver.getId(), driverUserId);
        notifications.notify(payment.getCustomerId(), NotificationType.PAYMENT_CONFIRMED, "Đã thanh toán đơn " + shipment.getShipmentCode(),
                "Tài xế xác nhận đã nhận " + vnd(payment.getAmount()) + " tiền mặt cho đơn " + shipment.getShipmentCode() + ".", "SHIPMENT", shipmentId,
                "PAYMENT_CONFIRMED:" + payment.getId());
        return driverView(payment, shipment, driver.getId(), carriers);
    }

    // ------------------------------------------------------------------ admin

    @Transactional(readOnly = true)
    public PageResponse<AdminPaymentView> list(PaymentStatus status, int page, int size) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100));
        Page<ShipmentPayment> result = status == null ? payments.findAllByOrderByCreatedAtDesc(pageable) : payments.findByStatusOrderByCreatedAtAsc(status, pageable);
        Map<UUID, Shipment> byShipment = shipments.findAllById(result.getContent().stream().map(ShipmentPayment::getShipmentId).toList()).stream()
                .collect(Collectors.toMap(Shipment::getId, Function.identity()));
        Map<UUID, User> customers = users.findAllById(result.getContent().stream().map(ShipmentPayment::getCustomerId).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        return PageResponse.of(result, p -> adminView(p, byShipment.get(p.getShipmentId()), customers.get(p.getCustomerId())));
    }

    @Transactional
    public AdminPaymentView confirmTransfer(UUID adminId, UUID paymentId) {
        ShipmentPayment payment = payments.findByIdForUpdate(paymentId).orElseThrow(PaymentService::noPayment);
        if (payment.getStatus() == PaymentStatus.PAID) throw alreadyPaid();
        if (payment.getStatus() != PaymentStatus.AWAITING_CONFIRMATION)
            throw BusinessRuleException.conflict(PaymentErrors.PAYMENT_NOT_AWAITING, "Khách hàng chưa báo chuyển khoản");
        Shipment shipment = shipments.findById(payment.getShipmentId()).orElseThrow(PaymentService::noPayment);
        payment.paidByTransfer(adminId, clock.instant());
        settle(payment, shipment, carriers(shipment), null, adminId);
        audit.record(adminId, "PAYMENT_TRANSFER_CONFIRMED", "PAYMENT", payment.getId(), shipment.getShipmentCode() + " " + payment.getAmount() + " ref=" + payment.getTransferReference());
        notifications.notify(payment.getCustomerId(), NotificationType.PAYMENT_CONFIRMED, "Đã nhận thanh toán đơn " + shipment.getShipmentCode(),
                "TruckGo đã nhận " + vnd(payment.getAmount()) + " chuyển khoản cho đơn " + shipment.getShipmentCode() + ".", "SHIPMENT", shipment.getId(),
                "PAYMENT_CONFIRMED:" + payment.getId());
        return adminView(payment, shipment, users.findById(payment.getCustomerId()).orElse(null));
    }

    @Transactional
    public AdminPaymentView rejectTransfer(UUID adminId, UUID paymentId, String reason) {
        ShipmentPayment payment = payments.findByIdForUpdate(paymentId).orElseThrow(PaymentService::noPayment);
        if (payment.getStatus() != PaymentStatus.AWAITING_CONFIRMATION)
            throw BusinessRuleException.conflict(PaymentErrors.PAYMENT_NOT_AWAITING, "Khoản thanh toán không ở trạng thái chờ xác nhận");
        Shipment shipment = shipments.findById(payment.getShipmentId()).orElseThrow(PaymentService::noPayment);
        String ref = payment.getTransferReference();
        payment.rejectTransfer(reason.trim(), clock.instant());
        payments.flush();
        audit.record(adminId, "PAYMENT_TRANSFER_REJECTED", "PAYMENT", payment.getId(), shipment.getShipmentCode() + " ref=" + ref + ": " + reason.trim());
        notifications.notify(payment.getCustomerId(), NotificationType.PAYMENT_REJECTED, "Chưa nhận được chuyển khoản đơn " + shipment.getShipmentCode(),
                "TruckGo chưa xác nhận được giao dịch " + ref + ": " + reason.trim(), "SHIPMENT", shipment.getId(), "PAYMENT_REJECTED:" + payment.getId() + ":" + ref);
        return adminView(payment, shipment, users.findById(payment.getCustomerId()).orElse(null));
    }

    /**
     * Called by the online gateway integration after a verified successful callback. Idempotent: a payment already paid
     * is left alone (returns false). Only PENDING payments are settled online.
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public boolean markPaidOnline(UUID paymentId, String gatewayReference) {
        ShipmentPayment payment = payments.findByIdForUpdate(paymentId).orElseThrow(PaymentService::noPayment);
        if (payment.getStatus() == PaymentStatus.PAID) return false;
        Shipment shipment = shipments.findById(payment.getShipmentId()).orElseThrow(PaymentService::noPayment);
        payment.paidOnline(gatewayReference, clock.instant());
        settle(payment, shipment, carriers(shipment), null, null);
        notifications.notify(payment.getCustomerId(), NotificationType.PAYMENT_CONFIRMED, "Đã nhận thanh toán đơn " + shipment.getShipmentCode(),
                "TruckGo đã nhận " + vnd(payment.getAmount()) + " thanh toán trực tuyến cho đơn " + shipment.getShipmentCode() + ".", "SHIPMENT", shipment.getId(),
                "PAYMENT_CONFIRMED:" + payment.getId());
        return true;
    }

    /**
     * A bank transfer for this order appeared on the platform's statement. Settles a PENDING or AWAITING payment once;
     * false when it was already paid. actor is null for automatic matching.
     */
    @Transactional
    public boolean markPaidByBankStatement(UUID paymentId, String reference, UUID actor) {
        ShipmentPayment payment = payments.findByIdForUpdate(paymentId).orElseThrow(PaymentService::noPayment);
        if (payment.getStatus() == PaymentStatus.PAID) return false;
        Shipment shipment = shipments.findById(payment.getShipmentId()).orElseThrow(PaymentService::noPayment);
        payment.paidByBankStatement(reference.length() > 100 ? reference.substring(0, 100) : reference, actor, clock.instant());
        settle(payment, shipment, carriers(shipment), null, actor);
        if (actor != null) audit.record(actor, "PAYMENT_TRANSFER_MATCHED", "PAYMENT", payment.getId(), shipment.getShipmentCode() + " " + payment.getAmount() + " ref=" + reference);
        notifications.notify(payment.getCustomerId(), NotificationType.PAYMENT_CONFIRMED, "Đã nhận thanh toán đơn " + shipment.getShipmentCode(),
                "TruckGo đã nhận " + vnd(payment.getAmount()) + " chuyển khoản cho đơn " + shipment.getShipmentCode() + ".", "SHIPMENT", shipment.getId(),
                "PAYMENT_CONFIRMED:" + payment.getId());
        return true;
    }

    /** An admin records cash the lead driver collected (e.g. the driver forgot to confirm in the app). */
    @Transactional
    public AdminPaymentView recordCash(UUID adminId, UUID paymentId) {
        ShipmentPayment payment = payments.findByIdForUpdate(paymentId).orElseThrow(PaymentService::noPayment);
        requireCashable(payment);
        Shipment shipment = shipments.findById(payment.getShipmentId()).orElseThrow(PaymentService::noPayment);
        List<UUID> carriers = carriers(shipment);
        UUID collector = shipment.getAssignedDriverId() != null ? shipment.getAssignedDriverId() : carriers.get(0);
        payment.paidInCash(collector, adminId, clock.instant());
        settle(payment, shipment, carriers, collector, adminId);
        audit.record(adminId, "PAYMENT_CASH_RECORDED", "PAYMENT", payment.getId(), shipment.getShipmentCode() + " " + payment.getAmount() + " collector=" + collector);
        return adminView(payment, shipment, users.findById(payment.getCustomerId()).orElse(null));
    }

    // ------------------------------------------------------------------ settlement

    /**
     * Books every carrier's earning and, for cash, the full amount as collected by the collector. Shares are equal; the
     * lead (first carrier) takes the remainder.
     */
    private void settle(ShipmentPayment payment, Shipment shipment, List<UUID> carriers, UUID cashCollector, UUID actor) {
        payments.flush();
        Instant now = clock.instant();
        String code = shipment.getShipmentCode();
        for (Settlement.Share share : shares(payment, shipment, carriers)) {
            if (share.earning().signum() > 0)
                ledger.save(new WalletEntry(share.driverId(), WalletEntryType.EARNING, share.earning(), shipment.getId(), null,
                        "Thu nhập đơn " + code + " (hoa hồng " + vnd(share.commission()) + ")", actor, now));
        }
        if (cashCollector != null && payment.getAmount().signum() > 0)
            ledger.save(new WalletEntry(cashCollector, WalletEntryType.CASH_COLLECTED, payment.getAmount().negate(), shipment.getId(), null,
                    "Thu tiền mặt đơn " + code, actor, now));
        ledger.flush();
        if (publisher != null) publisher.publishEvent(new PaymentSettledEvent(payment.getId(), shipment.getId(), payment.getCustomerId()));
        log.info("Payment settled payment={} shipment={} method={} drivers={}", payment.getId(), shipment.getId(), payment.getMethod(), carriers.size());
    }

    /**
     * Each carrier's share. PAYLOAD payments weight every driver by the max payload of the vehicle they drove on this
     * order (lead: the order's vehicle; others: their assignment's vehicle); anything unknown falls back to equal shares.
     */
    List<Settlement.Share> shares(ShipmentPayment payment, Shipment shipment, List<UUID> carriers) {
        if (payment.getSplitMode() != FinanceProperties.SplitMode.PAYLOAD || carriers.size() < 2 || vehicles == null)
            return Settlement.split(payment.getAmount(), payment.getCommissionAmount(), carriers);
        Map<UUID, UUID> vehicleOf = new java.util.HashMap<>();
        for (ShipmentAssignment a : assignments.findByShipmentIdAndStatusOrderBySlotNoAsc(shipment.getId(), AssignmentStatus.FINISHED))
            vehicleOf.putIfAbsent(a.getDriverId(), a.getVehicleId());
        if (shipment.getAssignedDriverId() != null && shipment.getAssignedVehicleId() != null)
            vehicleOf.put(shipment.getAssignedDriverId(), shipment.getAssignedVehicleId());
        Map<UUID, Integer> payload = vehicles.findAllById(vehicleOf.values()).stream()
                .filter(v -> v.getMaxPayloadKg() != null)
                .collect(Collectors.toMap(com.truckgo.vehicle.Vehicle::getId, com.truckgo.vehicle.Vehicle::getMaxPayloadKg));
        List<Integer> weights = carriers.stream().map(d -> vehicleOf.containsKey(d) ? payload.get(vehicleOf.get(d)) : null).toList();
        return Settlement.splitWeighted(payment.getAmount(), payment.getCommissionAmount(), carriers, weights);
    }

    /** Drivers who carried the order, lead first; falls back to the lead assignment for orders without assignment rows. */
    List<UUID> carriers(Shipment shipment) {
        Set<UUID> ids = new LinkedHashSet<>();
        if (shipment.getAssignedDriverId() != null) ids.add(shipment.getAssignedDriverId());
        for (ShipmentAssignment a : assignments.findByShipmentIdAndStatusOrderBySlotNoAsc(shipment.getId(), AssignmentStatus.FINISHED)) ids.add(a.getDriverId());
        if (ids.isEmpty()) throw new ResourceNotFoundException("Đơn không có tài xế");
        return new ArrayList<>(ids);
    }

    // ------------------------------------------------------------------ helpers

    private static void requireCashable(ShipmentPayment payment) {
        if (payment.getStatus() == PaymentStatus.PAID) throw alreadyPaid();
        if (payment.getStatus() == PaymentStatus.AWAITING_CONFIRMATION)
            throw BusinessRuleException.conflict(PaymentErrors.PAYMENT_AWAITING_CONFIRMATION,
                    "Khách hàng đã báo chuyển khoản; quản trị viên cần xác nhận hoặc từ chối trước");
    }

    private Shipment ownedShipment(UUID customerId, UUID shipmentId) {
        return shipments.findById(shipmentId).filter(s -> s.isOwnedBy(customerId)).orElseThrow(PaymentService::noPayment);
    }

    private DriverProfile driverOf(UUID userId) {
        return drivers.findByUserId(userId).orElseThrow(PaymentService::noPayment);
    }

    private PaymentView customerView(ShipmentPayment p, Shipment s) {
        BankInfo bank = properties.bankConfigured() ? new BankInfo(properties.bankName(), properties.bankAccountNumber(), properties.bankAccountHolder()) : null;
        return new PaymentView(p.getId(), p.getShipmentId(), s.getShipmentCode(), p.getAmount(), p.getStatus(), p.getMethod(), p.getTransferReference(),
                p.getRejectionReason(), p.getReportedAt(), p.getPaidAt(), bank, properties.transferPrefix() + " " + s.getShipmentCode(), refunded(p));
    }

    private DriverPaymentView driverView(ShipmentPayment p, Shipment s, UUID driverId, List<UUID> carriers) {
        Settlement.Share mine = shares(p, s, carriers).stream()
                .filter(x -> x.driverId().equals(driverId)).findFirst().orElseThrow();
        boolean lead = driverId.equals(s.getAssignedDriverId());
        return new DriverPaymentView(p.getId(), p.getShipmentId(), s.getShipmentCode(), p.getAmount(), p.getStatus(), p.getMethod(), p.getPaidAt(),
                lead, lead && p.getStatus() == PaymentStatus.PENDING, mine.gross(), mine.commission(), mine.earning());
    }

    private AdminPaymentView adminView(ShipmentPayment p, Shipment s, User customer) {
        return new AdminPaymentView(p.getId(), p.getShipmentId(), s == null ? null : s.getShipmentCode(), customer == null ? null : customer.getFullName(),
                p.getAmount(), p.getCommissionRate(), p.getCommissionAmount(), p.getStatus(), p.getMethod(), p.getTransferReference(), p.getRejectionReason(),
                p.getReportedAt(), p.getPaidAt(), p.getCreatedAt(), refunded(p));
    }

    static String vnd(BigDecimal amount) {
        return NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(amount) + " đ";
    }

    private static ResourceNotFoundException noPayment() { return new ResourceNotFoundException("Không tìm thấy khoản thanh toán"); }

    private static BusinessRuleException alreadyPaid() { return BusinessRuleException.conflict(PaymentErrors.PAYMENT_ALREADY_PAID, "Đơn đã được thanh toán"); }
}
