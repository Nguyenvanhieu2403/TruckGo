package com.truckgo.invoice;

import com.truckgo.admin.AdminAuditService;
import com.truckgo.common.exception.BusinessRuleException;
import com.truckgo.common.exception.FieldErrorException;
import com.truckgo.common.exception.ResourceNotFoundException;
import com.truckgo.common.response.PageResponse;
import com.truckgo.notification.NotificationService;
import com.truckgo.notification.NotificationType;
import com.truckgo.payment.PaymentSettledEvent;
import com.truckgo.payment.PaymentStatus;
import com.truckgo.payment.ShipmentPayment;
import com.truckgo.payment.ShipmentPaymentRepository;
import com.truckgo.security.AuthenticatedUser;
import com.truckgo.shipment.Shipment;
import com.truckgo.shipment.ShipmentRepository;
import com.truckgo.user.User;
import com.truckgo.user.UserRepository;
import com.truckgo.user.UserRole;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * VAT e-invoices for paid orders (Sprint 9). Customers keep invoicing details (individual, or company with tax code);
 * an invoice is requested per paid order, or issued automatically after payment when the customer opted in. Issuing
 * goes through the configured {@link EInvoiceProvider}; failures are kept and can be retried by an admin, who can also
 * cancel an issued invoice (e.g. after a full refund) so a new one can be issued.
 */
@Service
public class EInvoiceService {
    private static final Logger log = LoggerFactory.getLogger(EInvoiceService.class);
    private static final Pattern TAX_CODE = Pattern.compile("\\d{10}(-\\d{3})?|\\d{12}");
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");

    public record ProfileView(InvoiceProfile.BuyerType buyerType, String buyerName, String companyName, String taxCode, String address, String email, boolean autoIssue) {
        static ProfileView from(InvoiceProfile p) {
            return new ProfileView(p.getBuyerType(), p.getBuyerName(), p.getCompanyName(), p.getTaxCode(), p.getAddress(), p.getEmail(), p.isAutoIssue());
        }
    }
    public record InvoiceView(UUID id, UUID shipmentId, String shipmentCode, EInvoice.Status status, String provider, InvoiceProfile.BuyerType buyerType,
                              String buyerName, String companyName, String taxCode, String address, String email, String itemName, BigDecimal amountBeforeTax,
                              BigDecimal vatRate, BigDecimal vatAmount, BigDecimal totalAmount, String series, String invoiceNo, String lookupCode,
                              Instant issuedAt, String failureReason, Instant cancelledAt, String cancelReason, Instant createdAt) { }
    /** What the customer sees on an order: whether invoicing is on, whether they can request one now, and the invoice if any. */
    public record OrderInvoice(boolean enabled, boolean canRequest, boolean hasProfile, InvoiceView invoice) { }

    private final EInvoiceRepository invoices;
    private final InvoiceProfileRepository profiles;
    private final ShipmentPaymentRepository payments;
    private final ShipmentRepository shipments;
    private final UserRepository users;
    private final NotificationService notifications;
    private final AdminAuditService audit;
    private final EInvoiceProperties properties;
    private final List<EInvoiceProvider> providers;
    private final Clock clock;

    public EInvoiceService(EInvoiceRepository invoices, InvoiceProfileRepository profiles, ShipmentPaymentRepository payments, ShipmentRepository shipments,
                           UserRepository users, NotificationService notifications, AdminAuditService audit, EInvoiceProperties properties,
                           List<EInvoiceProvider> providers, Clock clock) {
        this.invoices = invoices;
        this.profiles = profiles;
        this.payments = payments;
        this.shipments = shipments;
        this.users = users;
        this.notifications = notifications;
        this.audit = audit;
        this.properties = properties;
        this.providers = providers;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ profile

    @Transactional(readOnly = true)
    public Optional<ProfileView> profile(UUID userId) { return profiles.findById(userId).map(ProfileView::from); }

    @Transactional
    public ProfileView saveProfile(UUID userId, ProfileView in) {
        if (in.buyerType() == null) throw FieldErrorException.invalid("buyerType", "Chọn cá nhân hoặc doanh nghiệp");
        String name = clean(in.buyerName()), company = clean(in.companyName()), tax = clean(in.taxCode()), address = clean(in.address()), email = clean(in.email());
        if (in.buyerType() == InvoiceProfile.BuyerType.COMPANY) {
            if (company == null) throw FieldErrorException.invalid("companyName", "Nhập tên doanh nghiệp");
            if (tax == null || !TAX_CODE.matcher(tax).matches()) throw FieldErrorException.invalid("taxCode", "Mã số thuế gồm 10 số, 10 số-3 số hoặc 12 số");
            if (address == null) throw FieldErrorException.invalid("address", "Nhập địa chỉ doanh nghiệp");
        } else if (name == null) {
            name = users.findById(userId).map(User::getFullName).orElse(null);
        }
        if (tax != null && !TAX_CODE.matcher(tax).matches()) throw FieldErrorException.invalid("taxCode", "Mã số thuế không hợp lệ");
        if (email != null && !EMAIL.matcher(email).matches()) throw FieldErrorException.invalid("email", "Email không hợp lệ");
        InvoiceProfile p = profiles.findById(userId).orElseGet(() -> new InvoiceProfile(userId));
        p.update(in.buyerType(), name, company, tax, address, email, in.autoIssue(), clock.instant());
        return ProfileView.from(profiles.saveAndFlush(p));
    }

    // ------------------------------------------------------------------ customer

    @Transactional(readOnly = true)
    public OrderInvoice forOrder(UUID customerId, UUID shipmentId) {
        Shipment s = owned(customerId, shipmentId);
        Optional<ShipmentPayment> payment = payments.findByShipmentId(s.getId());
        Optional<EInvoice> live = payment.flatMap(p -> invoices.findLive(p.getId()));
        boolean paid = payment.map(p -> p.getStatus() == PaymentStatus.PAID).orElse(false);
        EInvoice shown = live.orElseGet(() -> invoices.findFirstByShipmentIdOrderByCreatedAtDesc(s.getId()).orElse(null));
        return new OrderInvoice(properties.enabled(), properties.enabled() && paid && live.isEmpty(), profiles.existsById(customerId),
                shown == null ? null : view(shown, s));
    }

    @Transactional
    public OrderInvoice request(UUID customerId, UUID shipmentId) {
        Shipment s = owned(customerId, shipmentId);
        ShipmentPayment p = payments.findByShipmentIdForUpdate(s.getId()).orElseThrow(() -> BusinessRuleException.conflict("PAYMENT_NOT_PAID", "Đơn chưa thanh toán"));
        if (p.getStatus() != PaymentStatus.PAID) throw BusinessRuleException.conflict("PAYMENT_NOT_PAID", "Chỉ xuất hóa đơn cho đơn đã thanh toán");
        InvoiceProfile profile = profiles.findById(customerId)
                .orElseThrow(() -> BusinessRuleException.conflict("INVOICE_PROFILE_MISSING", "Hãy nhập thông tin xuất hóa đơn trước"));
        create(p, s, profile);
        return forOrder(customerId, shipmentId);
    }

    /** Auto-issue after payment for customers who opted in; runs after the payment committed, in its own transaction. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onPaymentSettled(PaymentSettledEvent event) {
        if (!properties.enabled()) return;
        try {
            profiles.findById(event.customerId()).filter(InvoiceProfile::isAutoIssue).ifPresent(profile -> {
                ShipmentPayment p = payments.findByIdForUpdate(event.paymentId()).orElseThrow();
                if (invoices.findLive(p.getId()).isPresent()) return;
                create(p, shipments.findById(event.shipmentId()).orElseThrow(), profile);
            });
        } catch (RuntimeException ex) {
            log.warn("Auto e-invoice failed payment={}: {}", event.paymentId(), ex.getMessage());
        }
    }

    // ------------------------------------------------------------------ documents

    @Transactional(readOnly = true)
    public EInvoiceProvider.Document document(AuthenticatedUser viewer, UUID invoiceId) {
        EInvoice i = invoices.findById(invoiceId).orElseThrow(EInvoiceService::notFound);
        if (viewer.role() != UserRole.ADMIN && !i.getCustomerId().equals(viewer.id())) throw notFound();
        if (i.getStatus() != EInvoice.Status.ISSUED && i.getStatus() != EInvoice.Status.CANCELLED)
            throw BusinessRuleException.conflict("INVOICE_NOT_ISSUED", "Hóa đơn chưa được phát hành");
        return provider(i.getProvider()).document(i, properties);
    }

    // ------------------------------------------------------------------ admin

    @Transactional(readOnly = true)
    public PageResponse<InvoiceView> list(EInvoice.Status status, int page, int size) {
        var pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100), Sort.by(Sort.Direction.DESC, "createdAt"));
        var rows = status == null ? invoices.findAll(pageable) : invoices.findByStatus(status, pageable);
        return PageResponse.of(rows, i -> view(i, shipments.findById(i.getShipmentId()).orElse(null)));
    }

    @Transactional
    public InvoiceView retry(UUID adminId, UUID id) {
        EInvoice i = invoices.findByIdForUpdate(id).orElseThrow(EInvoiceService::notFound);
        if (i.getStatus() != EInvoice.Status.FAILED) throw BusinessRuleException.conflict("INVOICE_NOT_FAILED", "Chỉ phát hành lại hóa đơn bị lỗi");
        i.retrying(clock.instant());
        send(i);
        audit.record(adminId, "EINVOICE_RETRIED", "EINVOICE", i.getId(), i.getStatus().name());
        return view(i, shipments.findById(i.getShipmentId()).orElse(null));
    }

    @Transactional
    public InvoiceView cancel(UUID adminId, UUID id, String reason) {
        String why = clean(reason);
        if (why == null) throw FieldErrorException.invalid("reason", "Cần nêu lý do hủy");
        EInvoice i = invoices.findByIdForUpdate(id).orElseThrow(EInvoiceService::notFound);
        if (i.getStatus() == EInvoice.Status.CANCELLED) throw BusinessRuleException.conflict("INVOICE_CANCELLED", "Hóa đơn đã bị hủy");
        if (i.getStatus() == EInvoice.Status.ISSUED) provider(i.getProvider()).cancel(i, why);
        i.cancelled(why, adminId, clock.instant());
        invoices.flush();
        audit.record(adminId, "EINVOICE_CANCELLED", "EINVOICE", i.getId(), (i.getInvoiceNo() == null ? "-" : i.getSeries() + "/" + i.getInvoiceNo()) + ": " + why);
        notifications.notify(i.getCustomerId(), NotificationType.INVOICE_UPDATED, "Hóa đơn đã bị hủy",
                "Hóa đơn " + (i.getInvoiceNo() == null ? "" : "số " + i.getInvoiceNo() + " ") + "đã bị hủy. Lý do: " + why, "SHIPMENT", i.getShipmentId());
        return view(i, shipments.findById(i.getShipmentId()).orElse(null));
    }

    // ------------------------------------------------------------------ internals

    private void create(ShipmentPayment p, Shipment s, InvoiceProfile profile) {
        if (!properties.enabled()) throw new BusinessRuleException(HttpStatus.SERVICE_UNAVAILABLE, "EINVOICE_DISABLED", "Chưa bật hóa đơn điện tử");
        if (invoices.findLive(p.getId()).isPresent()) throw BusinessRuleException.conflict("INVOICE_EXISTS", "Đơn đã có hóa đơn");
        EInvoice i = new EInvoice(p.getId(), s.getId(), p.getCustomerId(), properties.provider().trim().toLowerCase(), profile.getBuyerType(), profile.getBuyerName(),
                profile.getCompanyName(), profile.getTaxCode(), profile.getAddress(), profile.getEmail(),
                properties.itemName() + " – đơn " + s.getShipmentCode(), p.getAmount(), properties.vatRate(), clock.instant());
        try {
            invoices.saveAndFlush(i);
        } catch (DataIntegrityViolationException ex) {
            throw BusinessRuleException.conflict("INVOICE_EXISTS", "Đơn đã có hóa đơn");
        }
        send(i);
    }

    private void send(EInvoice i) {
        Instant now = clock.instant();
        try {
            EInvoiceProvider.Issued issued = provider(i.getProvider()).issue(i, properties);
            i.issued(issued.series(), issued.invoiceNo(), issued.lookupCode(), issued.providerRef(), now);
            notifications.notify(i.getCustomerId(), NotificationType.INVOICE_UPDATED, "Đã xuất hóa đơn " + issued.invoiceNo(),
                    "Hóa đơn điện tử ký hiệu " + issued.series() + " số " + issued.invoiceNo() + " đã được phát hành. Mã tra cứu: " + issued.lookupCode() + ".",
                    "SHIPMENT", i.getShipmentId());
            log.info("E-invoice issued id={} no={}/{}", i.getId(), issued.series(), issued.invoiceNo());
        } catch (RuntimeException ex) {
            i.failed(ex.getMessage(), now);
            log.warn("E-invoice failed id={}: {}", i.getId(), ex.getMessage());
        }
        invoices.flush();
    }

    private EInvoiceProvider provider(String code) {
        return providers.stream().filter(p -> p.code().equalsIgnoreCase(code)).findFirst()
                .orElseThrow(() -> new BusinessRuleException(HttpStatus.SERVICE_UNAVAILABLE, "EINVOICE_PROVIDER_MISSING", "Chưa có kết nối nhà cung cấp hóa đơn " + code));
    }

    private Shipment owned(UUID customerId, UUID shipmentId) {
        return shipments.findById(shipmentId).filter(s -> s.isOwnedBy(customerId)).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn hàng"));
    }

    private static InvoiceView view(EInvoice i, Shipment s) {
        return new InvoiceView(i.getId(), i.getShipmentId(), s == null ? null : s.getShipmentCode(), i.getStatus(), i.getProvider(), i.getBuyerType(), i.getBuyerName(),
                i.getCompanyName(), i.getTaxCode(), i.getAddress(), i.getEmail(), i.getItemName(), i.getAmountBeforeTax(), i.getVatRate(), i.getVatAmount(),
                i.getTotalAmount(), i.getSeries(), i.getInvoiceNo(), i.getLookupCode(), i.getIssuedAt(), i.getFailureReason(), i.getCancelledAt(),
                i.getCancelReason(), i.getCreatedAt());
    }

    private static String clean(String v) { return v == null || v.isBlank() ? null : v.trim(); }

    private static ResourceNotFoundException notFound() { return new ResourceNotFoundException("Không tìm thấy hóa đơn"); }
}
