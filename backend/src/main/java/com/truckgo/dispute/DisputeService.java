package com.truckgo.dispute;

import com.truckgo.admin.AdminAuditService;
import com.truckgo.common.exception.BusinessRuleException;
import com.truckgo.common.exception.ResourceNotFoundException;
import com.truckgo.common.response.PageResponse;
import com.truckgo.dispute.DisputeDtos.CreateDisputeRequest;
import com.truckgo.dispute.DisputeDtos.DisputeView;
import com.truckgo.dispute.DisputeDtos.ResolveDisputeRequest;
import com.truckgo.notification.NotificationService;
import com.truckgo.notification.NotificationType;
import com.truckgo.payment.PaymentRefundRepository;
import com.truckgo.payment.RefundService;
import com.truckgo.payment.ShipmentPayment;
import com.truckgo.payment.ShipmentPaymentRepository;
import com.truckgo.shipment.AttachmentFileType;
import com.truckgo.shipment.Shipment;
import com.truckgo.shipment.ShipmentAttachment;
import com.truckgo.shipment.ShipmentAttachmentRepository;
import com.truckgo.shipment.ShipmentAttachmentService;
import com.truckgo.shipment.ShipmentMapper;
import com.truckgo.shipment.ShipmentRepository;
import com.truckgo.shipment.ShipmentStatus;
import com.truckgo.shipment.dto.ShipmentResponses.AttachmentResponse;
import com.truckgo.user.User;
import com.truckgo.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Customer complaints about an order (Sprint 8).
 * <ul>
 *   <li>Allowed once a driver was assigned, during the trip and up to {@code app.disputes.window} (default 30 days)
 *   after it ended. One open complaint per order at a time.</li>
 *   <li>Evidence photos are uploaded as DISPUTE_PHOTO attachments of the order and linked to the complaint.</li>
 *   <li>An admin takes it into review and resolves it (accepted, optionally with a refund recorded in the same
 *   transaction, or rejected). The customer is notified at each step.</li>
 * </ul>
 */
@Service
public class DisputeService {
    private static final Logger log = LoggerFactory.getLogger(DisputeService.class);
    private static final Set<ShipmentStatus> ENDED = EnumSet.of(ShipmentStatus.COMPLETED, ShipmentStatus.RETURNED, ShipmentStatus.CANCELLED, ShipmentStatus.DELIVERED);
    private static final Set<Dispute.Status> OPEN = EnumSet.of(Dispute.Status.OPEN, Dispute.Status.IN_REVIEW);

    private final DisputeRepository disputes;
    private final ShipmentRepository shipments;
    private final ShipmentAttachmentRepository attachments;
    private final ShipmentAttachmentService attachmentService;
    private final ShipmentMapper mapper;
    private final ShipmentPaymentRepository payments;
    private final PaymentRefundRepository refunds;
    private final RefundService refundService;
    private final UserRepository users;
    private final NotificationService notifications;
    private final AdminAuditService audit;
    private final Duration window;
    private final Clock clock;

    public DisputeService(DisputeRepository disputes, ShipmentRepository shipments, ShipmentAttachmentRepository attachments,
                          ShipmentAttachmentService attachmentService, ShipmentMapper mapper, ShipmentPaymentRepository payments,
                          PaymentRefundRepository refunds, RefundService refundService, UserRepository users, NotificationService notifications,
                          AdminAuditService audit, @Value("${app.disputes.window:30d}") Duration window, Clock clock) {
        this.disputes = disputes;
        this.shipments = shipments;
        this.attachments = attachments;
        this.attachmentService = attachmentService;
        this.mapper = mapper;
        this.payments = payments;
        this.refunds = refunds;
        this.refundService = refundService;
        this.users = users;
        this.notifications = notifications;
        this.audit = audit;
        this.window = window;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ customer

    /** Evidence photo, uploaded before the complaint is sent. */
    public AttachmentResponse uploadEvidence(UUID customerId, UUID shipmentId, MultipartFile file) {
        ShipmentAttachment saved = attachmentService.store(shipmentId, file, AttachmentFileType.DISPUTE_PHOTO, customerId, s -> requireEligible(s, customerId));
        return mapper.attachment(shipments.findById(shipmentId).orElseThrow(), saved);
    }

    @Transactional
    public DisputeView create(UUID customerId, UUID shipmentId, CreateDisputeRequest request) {
        Shipment shipment = shipments.findByIdForUpdate(shipmentId).orElseThrow(DisputeService::notFoundShipment);
        requireEligible(shipment, customerId);
        if (disputes.existsByShipmentIdAndStatusIn(shipmentId, OPEN))
            throw new BusinessRuleException(HttpStatus.CONFLICT, "DISPUTE_ALREADY_OPEN", "Đơn này đang có khiếu nại chưa xử lý");
        List<UUID> ids = request.attachmentIds().stream().distinct().toList();
        Map<UUID, ShipmentAttachment> found = attachments.findAllById(ids).stream().collect(Collectors.toMap(ShipmentAttachment::getId, Function.identity()));
        for (UUID id : ids) {
            ShipmentAttachment a = found.get(id);
            if (a == null || !a.getShipmentId().equals(shipmentId) || a.getFileType() != AttachmentFileType.DISPUTE_PHOTO || !customerId.equals(a.getUploadedBy()))
                throw new BusinessRuleException(HttpStatus.UNPROCESSABLE_ENTITY, "DISPUTE_ATTACHMENT_INVALID", "Ảnh minh chứng không hợp lệ");
        }
        Dispute dispute = disputes.saveAndFlush(new Dispute(shipmentId, customerId, request.category(), request.description().trim(), clock.instant()));
        ids.forEach(id -> disputes.linkAttachment(dispute.getId(), id));
        log.info("Dispute opened dispute={} shipment={} category={}", dispute.getId(), shipmentId, dispute.getCategory());
        return view(dispute, shipment, null);
    }

    @Transactional(readOnly = true)
    public List<DisputeView> forCustomer(UUID customerId, UUID shipmentId) {
        Shipment shipment = shipments.findById(shipmentId).filter(s -> s.isOwnedBy(customerId)).orElseThrow(DisputeService::notFoundShipment);
        return disputes.findByShipmentIdOrderByCreatedAtDesc(shipmentId).stream().map(d -> view(d, shipment, null)).toList();
    }

    // ------------------------------------------------------------------ admin

    @Transactional(readOnly = true)
    public PageResponse<DisputeView> list(boolean openOnly, int page, int size) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100));
        var result = openOnly ? disputes.findByStatusInOrderByCreatedAtAsc(OPEN, pageable) : disputes.findAllByOrderByCreatedAtDesc(pageable);
        Map<UUID, Shipment> byId = shipments.findAllById(result.getContent().stream().map(Dispute::getShipmentId).toList()).stream()
                .collect(Collectors.toMap(Shipment::getId, Function.identity()));
        Map<UUID, User> customers = users.findAllById(result.getContent().stream().map(Dispute::getCustomerId).toList()).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        return PageResponse.of(result, d -> view(d, byId.get(d.getShipmentId()), customers.get(d.getCustomerId())));
    }

    @Transactional(readOnly = true)
    public DisputeView get(UUID disputeId) {
        Dispute d = disputes.findById(disputeId).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy khiếu nại"));
        return view(d, shipments.findById(d.getShipmentId()).orElse(null), users.findById(d.getCustomerId()).orElse(null));
    }

    @Transactional
    public DisputeView startReview(UUID adminId, UUID disputeId) {
        Dispute d = disputes.findById(disputeId).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy khiếu nại"));
        d.startReview(clock.instant());
        disputes.flush();
        Shipment s = shipments.findById(d.getShipmentId()).orElseThrow();
        notifications.notify(d.getCustomerId(), NotificationType.DISPUTE_UPDATED, "Khiếu nại đơn " + s.getShipmentCode() + " đang được xem xét",
                "TruckGo đã tiếp nhận và đang xem xét khiếu nại của bạn.", "SHIPMENT", s.getId());
        audit.record(adminId, "DISPUTE_IN_REVIEW", "DISPUTE", disputeId, s.getShipmentCode());
        return view(d, s, users.findById(d.getCustomerId()).orElse(null));
    }

    @Transactional
    public DisputeView resolve(UUID adminId, UUID disputeId, ResolveDisputeRequest request) {
        Dispute d = disputes.findById(disputeId).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy khiếu nại"));
        if (!d.getStatus().isOpen()) throw new BusinessRuleException(HttpStatus.CONFLICT, "DISPUTE_CLOSED", "Khiếu nại đã được xử lý");
        Shipment s = shipments.findById(d.getShipmentId()).orElseThrow();
        UUID refundId = null;
        if (request.refund() != null) {
            if (!request.accepted()) throw new BusinessRuleException(HttpStatus.UNPROCESSABLE_ENTITY, "REFUND_ON_REJECTED", "Không thể hoàn tiền khi từ chối khiếu nại");
            ShipmentPayment payment = payments.findByShipmentId(s.getId())
                    .orElseThrow(() -> new BusinessRuleException(HttpStatus.CONFLICT, "PAYMENT_NOT_PAID", "Đơn chưa có thanh toán để hoàn"));
            var r = request.refund();
            refundId = refundService.refund(adminId, payment.getId(),
                    new RefundService.RefundCommand(r.amount(), r.method(), r.reference(), r.reason(), r.driverDeduction()), d.getId()).id();
        }
        d.close(request.accepted(), request.resolution().trim(), refundId, adminId, clock.instant());
        disputes.flush();
        notifications.notify(d.getCustomerId(), NotificationType.DISPUTE_UPDATED,
                "Khiếu nại đơn " + s.getShipmentCode() + (request.accepted() ? " đã được giải quyết" : " không được chấp nhận"),
                request.resolution().trim(), "SHIPMENT", s.getId());
        audit.record(adminId, request.accepted() ? "DISPUTE_RESOLVED" : "DISPUTE_REJECTED", "DISPUTE", disputeId, s.getShipmentCode());
        log.info("Dispute closed dispute={} accepted={} refund={}", disputeId, request.accepted(), refundId);
        return view(d, s, users.findById(d.getCustomerId()).orElse(null));
    }

    // ------------------------------------------------------------------ internals

    private void requireEligible(Shipment shipment, UUID customerId) {
        if (!shipment.isOwnedBy(customerId)) throw notFoundShipment();
        if (shipment.getAssignedAt() == null)
            throw new BusinessRuleException(HttpStatus.CONFLICT, "DISPUTE_NOT_ALLOWED", "Chỉ khiếu nại được đơn đã có tài xế nhận");
        Instant ended = endedAt(shipment);
        if (ended != null && clock.instant().isAfter(ended.plus(window)))
            throw new BusinessRuleException(HttpStatus.CONFLICT, "DISPUTE_WINDOW_CLOSED", "Đã quá " + window.toDays() + " ngày kể từ khi đơn kết thúc");
    }

    private static Instant endedAt(Shipment s) {
        if (!ENDED.contains(s.getStatus())) return null;
        return switch (s.getStatus()) {
            case COMPLETED -> s.getCompletedAt();
            case RETURNED -> s.getReturnedAt();
            case DELIVERED -> s.getDeliveredAt();
            default -> s.getUpdatedAt();
        };
    }

    private DisputeView view(Dispute d, Shipment s, User customer) {
        BigDecimal refundAmount = d.getRefundId() == null ? null : refunds.findById(d.getRefundId()).map(r -> r.getAmount()).orElse(null);
        return new DisputeView(d.getId(), d.getShipmentId(), s == null ? null : s.getShipmentCode(), d.getCustomerId(), customer == null ? null : customer.getFullName(),
                d.getCategory(), d.getDescription(), d.getStatus(), d.getResolution(), d.getRefundId(), refundAmount, d.getResolvedAt(), d.getCreatedAt(),
                disputes.attachmentIds(d.getId()));
    }

    private static ResourceNotFoundException notFoundShipment() { return new ResourceNotFoundException("Không tìm thấy đơn hàng"); }
}
