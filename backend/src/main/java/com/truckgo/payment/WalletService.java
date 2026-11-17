package com.truckgo.payment;

import com.truckgo.admin.AdminAuditService;
import com.truckgo.common.exception.BusinessRuleException;
import com.truckgo.common.exception.ResourceNotFoundException;
import com.truckgo.common.response.PageResponse;
import com.truckgo.driver.DriverProfile;
import com.truckgo.driver.DriverProfileRepository;
import com.truckgo.notification.NotificationService;
import com.truckgo.notification.NotificationType;
import com.truckgo.payment.dto.PaymentDtos.BankInfo;
import com.truckgo.payment.dto.PaymentDtos.LedgerRequest;
import com.truckgo.payment.dto.PaymentDtos.PayoutRequest;
import com.truckgo.payment.dto.PaymentDtos.PayoutView;
import com.truckgo.payment.dto.PaymentDtos.WalletEntryView;
import com.truckgo.payment.dto.PaymentDtos.WalletView;
import com.truckgo.shipment.Shipment;
import com.truckgo.shipment.ShipmentRepository;
import com.truckgo.user.User;
import com.truckgo.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Driver wallets. Every money movement of one driver (payout request and payment, deposit, adjustment) takes the
 * driver's profile row lock first, so balance checks and ledger writes cannot interleave.
 */
@Service
public class WalletService {
    private static final Logger log = LoggerFactory.getLogger(WalletService.class);

    private final WalletEntryRepository ledger;
    private final DriverPayoutRepository payouts;
    private final DriverProfileRepository drivers;
    private final UserRepository users;
    private final ShipmentRepository shipments;
    private final NotificationService notifications;
    private final AdminAuditService audit;
    private final FinanceProperties properties;
    private final Clock clock;

    public WalletService(WalletEntryRepository ledger, DriverPayoutRepository payouts, DriverProfileRepository drivers, UserRepository users,
                         ShipmentRepository shipments, NotificationService notifications, AdminAuditService audit, FinanceProperties properties, Clock clock) {
        this.ledger = ledger;
        this.payouts = payouts;
        this.drivers = drivers;
        this.users = users;
        this.shipments = shipments;
        this.notifications = notifications;
        this.audit = audit;
        this.properties = properties;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ driver

    @Transactional(readOnly = true)
    public WalletView wallet(UUID driverUserId) {
        return walletOf(driverOf(driverUserId).getId());
    }

    @Transactional(readOnly = true)
    public PageResponse<WalletEntryView> entries(UUID driverUserId, int page, int size) {
        return entriesOf(driverOf(driverUserId).getId(), page, size);
    }

    @Transactional(readOnly = true)
    public PageResponse<PayoutView> myPayouts(UUID driverUserId, int page, int size) {
        DriverProfile driver = driverOf(driverUserId);
        Page<DriverPayout> result = payouts.findByDriverIdOrderByRequestedAtDesc(driver.getId(), pageable(page, size));
        String name = users.findById(driver.getUserId()).map(User::getFullName).orElse(null);
        return PageResponse.of(result, p -> view(p, name));
    }

    @Transactional
    public PayoutView requestPayout(UUID driverUserId, PayoutRequest request) {
        DriverProfile driver = drivers.findByIdForUpdate(driverOf(driverUserId).getId()).orElseThrow(WalletService::notFound);
        BigDecimal amount = request.amount();
        if (amount.compareTo(properties.payoutMinimum()) < 0)
            throw BusinessRuleException.conflict(PaymentErrors.PAYOUT_BELOW_MINIMUM, "Số tiền rút tối thiểu là " + PaymentService.vnd(properties.payoutMinimum()));
        if (payouts.requestedTotal(driver.getId()).signum() > 0)
            throw BusinessRuleException.conflict(PaymentErrors.PAYOUT_ALREADY_REQUESTED, "Bạn đang có một yêu cầu rút tiền chờ xử lý");
        BigDecimal balance = ledger.balance(driver.getId());
        if (amount.compareTo(balance) > 0)
            throw BusinessRuleException.conflict(PaymentErrors.INSUFFICIENT_BALANCE, "Số dư khả dụng chỉ còn " + PaymentService.vnd(balance.max(BigDecimal.ZERO)));
        DriverPayout payout;
        try {
            payout = payouts.saveAndFlush(new DriverPayout(driver.getId(), amount, request.bankName().trim(), request.accountNumber().trim(),
                    request.accountHolder().trim(), clock.instant()));
        } catch (DataIntegrityViolationException ex) {
            throw BusinessRuleException.conflict(PaymentErrors.PAYOUT_ALREADY_REQUESTED, "Bạn đang có một yêu cầu rút tiền chờ xử lý");
        }
        log.info("Payout requested payout={} driver={} amount={}", payout.getId(), driver.getId(), amount);
        return view(payout, users.findById(driver.getUserId()).map(User::getFullName).orElse(null));
    }

    @Transactional
    public PayoutView cancelPayout(UUID driverUserId, UUID payoutId) {
        DriverProfile driver = driverOf(driverUserId);
        DriverPayout payout = payouts.findByIdForUpdate(payoutId).filter(p -> p.getDriverId().equals(driver.getId())).orElseThrow(WalletService::notFound);
        requireRequested(payout);
        payout.cancelled(driverUserId, clock.instant());
        payouts.flush();
        return view(payout, users.findById(driver.getUserId()).map(User::getFullName).orElse(null));
    }

    // ------------------------------------------------------------------ admin

    @Transactional(readOnly = true)
    public PageResponse<PayoutView> payouts(PayoutStatus status, int page, int size) {
        Page<DriverPayout> result = status == null ? payouts.findAllByOrderByRequestedAtDesc(pageable(page, size))
                : payouts.findByStatusOrderByRequestedAtAsc(status, pageable(page, size));
        Map<UUID, String> names = driverNames(result.getContent().stream().map(DriverPayout::getDriverId).collect(Collectors.toSet()));
        return PageResponse.of(result, p -> view(p, names.get(p.getDriverId())));
    }

    /** The admin has sent the money; the ledger is debited. The balance is re-checked under the driver's lock. */
    @Transactional
    public PayoutView pay(UUID adminId, UUID payoutId, String reference) {
        DriverPayout payout = payouts.findById(payoutId).orElseThrow(WalletService::notFound);
        DriverProfile driver = drivers.findByIdForUpdate(payout.getDriverId()).orElseThrow(WalletService::notFound);
        payout = payouts.findByIdForUpdate(payoutId).orElseThrow(WalletService::notFound);
        requireRequested(payout);
        BigDecimal balance = ledger.balance(driver.getId());
        if (payout.getAmount().compareTo(balance) > 0)
            throw BusinessRuleException.conflict(PaymentErrors.INSUFFICIENT_BALANCE, "Số dư của tài xế hiện chỉ còn " + PaymentService.vnd(balance));
        Instant now = clock.instant();
        payout.paid(adminId, reference.trim(), now);
        payouts.flush();
        ledger.saveAndFlush(new WalletEntry(driver.getId(), WalletEntryType.PAYOUT, payout.getAmount().negate(), null, payout.getId(),
                "Chi trả về " + payout.getBankName() + " " + mask(payout.getAccountNumber()) + " (" + reference.trim() + ")", adminId, now));
        audit.record(adminId, "PAYOUT_PAID", "PAYOUT", payout.getId(), payout.getAmount() + " ref=" + reference.trim());
        notifications.notify(driver.getUserId(), NotificationType.PAYOUT_PAID, "Đã chi trả " + PaymentService.vnd(payout.getAmount()),
                "TruckGo đã chuyển " + PaymentService.vnd(payout.getAmount()) + " vào tài khoản " + mask(payout.getAccountNumber()) + ".", null, null,
                "PAYOUT_PAID:" + payout.getId());
        return view(payout, users.findById(driver.getUserId()).map(User::getFullName).orElse(null));
    }

    @Transactional
    public PayoutView reject(UUID adminId, UUID payoutId, String reason) {
        DriverPayout payout = payouts.findByIdForUpdate(payoutId).orElseThrow(WalletService::notFound);
        requireRequested(payout);
        payout.rejected(adminId, reason.trim(), clock.instant());
        payouts.flush();
        audit.record(adminId, "PAYOUT_REJECTED", "PAYOUT", payout.getId(), reason.trim());
        DriverProfile driver = drivers.findById(payout.getDriverId()).orElseThrow(WalletService::notFound);
        notifications.notify(driver.getUserId(), NotificationType.PAYOUT_REJECTED, "Yêu cầu rút tiền bị từ chối", reason.trim(), null, null,
                "PAYOUT_REJECTED:" + payout.getId());
        return view(payout, users.findById(driver.getUserId()).map(User::getFullName).orElse(null));
    }

    /** Money the driver paid to the platform (usually commission on cash they collected). */
    @Transactional
    public WalletEntryView deposit(UUID adminId, UUID driverId, LedgerRequest request) {
        if (request.amount().signum() <= 0) throw new BusinessRuleException(HttpStatus.BAD_REQUEST, "INVALID_AMOUNT", "Số tiền nộp phải lớn hơn 0");
        return book(adminId, driverId, WalletEntryType.DEPOSIT, request, "WALLET_DEPOSIT");
    }

    @Transactional
    public WalletEntryView adjust(UUID adminId, UUID driverId, LedgerRequest request) {
        if (request.amount().signum() == 0) throw new BusinessRuleException(HttpStatus.BAD_REQUEST, "INVALID_AMOUNT", "Số tiền điều chỉnh phải khác 0");
        return book(adminId, driverId, WalletEntryType.ADJUSTMENT, request, "WALLET_ADJUSTMENT");
    }

    @Transactional(readOnly = true)
    public WalletView walletOf(UUID driverId) {
        BigDecimal balance = ledger.balance(driverId);
        BigDecimal pending = payouts.requestedTotal(driverId);
        BigDecimal available = balance.subtract(pending).max(BigDecimal.ZERO);
        BankInfo bank = properties.bankConfigured() ? new BankInfo(properties.bankName(), properties.bankAccountNumber(), properties.bankAccountHolder()) : null;
        return new WalletView(balance, pending, available, properties.payoutMinimum(), bank);
    }

    @Transactional(readOnly = true)
    public PageResponse<WalletEntryView> entriesOf(UUID driverId, int page, int size) {
        Page<WalletEntry> result = ledger.findByDriverIdOrderByCreatedAtDesc(driverId, pageable(page, size));
        Map<UUID, String> codes = shipments.findAllById(result.getContent().stream().map(WalletEntry::getShipmentId).filter(Objects::nonNull).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(Shipment::getId, Shipment::getShipmentCode));
        return PageResponse.of(result, e -> view(e, codes.get(e.getShipmentId())));
    }

    // ------------------------------------------------------------------ helpers

    private WalletEntryView book(UUID adminId, UUID driverId, WalletEntryType type, LedgerRequest request, String action) {
        DriverProfile driver = drivers.findByIdForUpdate(driverId).orElseThrow(WalletService::notFound);
        String note = request.note().trim();
        WalletEntry entry = ledger.saveAndFlush(new WalletEntry(driver.getId(), type, request.amount(), null, null, note, adminId, clock.instant()));
        audit.record(adminId, action, "DRIVER", driver.getId(), request.amount() + ": " + note);
        return view(entry, null);
    }

    private static void requireRequested(DriverPayout payout) {
        if (payout.getStatus() != PayoutStatus.REQUESTED)
            throw BusinessRuleException.conflict(PaymentErrors.PAYOUT_NOT_REQUESTED, "Yêu cầu rút tiền đã được xử lý");
    }

    private DriverProfile driverOf(UUID userId) {
        return drivers.findByUserId(userId).orElseThrow(WalletService::notFound);
    }

    private Map<UUID, String> driverNames(Collection<UUID> driverIds) {
        Map<UUID, DriverProfile> profiles = drivers.findAllById(driverIds).stream().collect(Collectors.toMap(DriverProfile::getId, Function.identity()));
        Map<UUID, User> byUser = users.findAllById(profiles.values().stream().map(DriverProfile::getUserId).toList()).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        return profiles.values().stream().filter(p -> byUser.containsKey(p.getUserId()))
                .collect(Collectors.toMap(DriverProfile::getId, p -> byUser.get(p.getUserId()).getFullName()));
    }

    static String mask(String account) {
        return account.length() <= 4 ? account : "•••" + account.substring(account.length() - 4);
    }

    private static PageRequest pageable(int page, int size) {
        return PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100));
    }

    private static PayoutView view(DriverPayout p, String driverName) {
        return new PayoutView(p.getId(), p.getDriverId(), driverName, p.getAmount(), p.getBankName(), p.getAccountNumber(), p.getAccountHolder(), p.getStatus(),
                p.getTransferReference(), p.getRejectionReason(), p.getRequestedAt(), p.getProcessedAt());
    }

    private static WalletEntryView view(WalletEntry e, String shipmentCode) {
        return new WalletEntryView(e.getId(), e.getType(), e.getAmount(), e.getShipmentId(), shipmentCode, e.getPayoutId(), e.getNote(), e.getCreatedAt());
    }

    private static ResourceNotFoundException notFound() { return new ResourceNotFoundException("Không tìm thấy ví hoặc yêu cầu rút tiền"); }
}
