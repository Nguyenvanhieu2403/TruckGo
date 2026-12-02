package com.truckgo.payment.bank;

import com.truckgo.admin.AdminAuditService;
import com.truckgo.common.exception.BusinessRuleException;
import com.truckgo.common.exception.ResourceNotFoundException;
import com.truckgo.common.response.PageResponse;
import com.truckgo.payment.FinanceProperties;
import com.truckgo.payment.PaymentService;
import com.truckgo.payment.PaymentStatus;
import com.truckgo.payment.ShipmentPayment;
import com.truckgo.payment.ShipmentPaymentRepository;
import com.truckgo.shipment.Shipment;
import com.truckgo.shipment.ShipmentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.NumberFormat;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Automatic reconciliation of bank transfers (Sprint 9). SePay calls the webhook for every transaction on the
 * platform's account; an incoming transfer whose content carries "<prefix> <order code>" and whose amount equals the
 * order's payment settles it at once (no admin step). Anything else — no code, unknown order, wrong amount, already
 * paid — waits in a queue where an admin matches it to an order or ignores it. Each SePay transaction is processed
 * once (unique provider id).
 */
@Service
public class BankReconciliationService {
    private static final Logger log = LoggerFactory.getLogger(BankReconciliationService.class);
    static final String PROVIDER = "SEPAY";

    public record TransferView(UUID id, String providerTxnId, String bank, String accountNumber, String transactionDate, BigDecimal amount, String content,
                               String referenceCode, BankTransfer.Status status, UUID paymentId, String shipmentCode, String note, Instant receivedAt, Instant resolvedAt) { }

    private final BankTransferRepository transfers;
    private final ShipmentRepository shipments;
    private final ShipmentPaymentRepository payments;
    private final PaymentService paymentService;
    private final FinanceProperties finance;
    private final SepayProperties properties;
    private final AdminAuditService audit;
    private final Clock clock;

    public BankReconciliationService(BankTransferRepository transfers, ShipmentRepository shipments, ShipmentPaymentRepository payments, PaymentService paymentService,
                                     FinanceProperties finance, SepayProperties properties, AdminAuditService audit, Clock clock) {
        this.transfers = transfers;
        this.shipments = shipments;
        this.payments = payments;
        this.paymentService = paymentService;
        this.finance = finance;
        this.properties = properties;
        this.audit = audit;
        this.clock = clock;
    }

    public boolean enabled() { return properties.enabled(); }

    /** Checks SePay's "Authorization: Apikey <key>" header in constant time. */
    public void authenticate(String authorization) {
        if (!properties.enabled()) throw new BusinessRuleException(HttpStatus.SERVICE_UNAVAILABLE, "SEPAY_DISABLED", "Chưa cấu hình webhook SePay");
        String given = authorization == null ? "" : authorization.trim();
        if (given.regionMatches(true, 0, "Apikey ", 0, 7)) given = given.substring(7).trim();
        if (!MessageDigest.isEqual(given.getBytes(StandardCharsets.UTF_8), properties.apiKey().trim().getBytes(StandardCharsets.UTF_8)))
            throw new BusinessRuleException(HttpStatus.UNAUTHORIZED, "SEPAY_UNAUTHORIZED", "Sai API key");
    }

    @Transactional
    public TransferView receive(Map<String, Object> body) {
        String txnId = str(body.get("id"));
        if (txnId == null || txnId.isBlank()) throw new BusinessRuleException(HttpStatus.BAD_REQUEST, "SEPAY_INVALID", "Thiếu id giao dịch");
        BigDecimal amount;
        try { amount = new BigDecimal(str(body.get("transferAmount"))); } catch (RuntimeException ex) {
            throw new BusinessRuleException(HttpStatus.BAD_REQUEST, "SEPAY_INVALID", "transferAmount không hợp lệ");
        }
        if (transfers.existsByProviderAndProviderTxnId(PROVIDER, txnId)) {
            log.info("SePay transaction {} already processed", txnId);
            return null;
        }
        Instant now = clock.instant();
        BankTransfer t = new BankTransfer(PROVIDER, txnId, str(body.get("gateway")), str(body.get("accountNumber")), str(body.get("transactionDate")), amount,
                str(body.get("content")), str(body.get("referenceCode")), now);
        try {
            transfers.saveAndFlush(t);
        } catch (DataIntegrityViolationException ex) {
            return null;   // the same notification arrived twice at once
        }
        if (!"in".equalsIgnoreCase(str(body.get("transferType")))) t.ignored("Giao dịch tiền ra", null, now);
        else if (properties.accountNumber() != null && !properties.accountNumber().isBlank() && !properties.accountNumber().trim().equals(t.getAccountNumber()))
            t.ignored("Tài khoản nhận khác tài khoản của TruckGo", null, now);
        else autoMatch(t);
        transfers.flush();
        log.info("SePay transaction {} amount={} -> {} ({})", txnId, amount, t.getStatus(), t.getNote());
        return view(t);
    }

    private void autoMatch(BankTransfer t) {
        Optional<String> code = TransferCodeMatcher.find(t.getContent(), finance.transferPrefix());
        if (code.isEmpty()) { t.unmatched("Không tìm thấy mã đơn trong nội dung chuyển khoản"); return; }
        Optional<Shipment> shipment = shipments.findByShipmentCode(code.get());
        if (shipment.isEmpty()) { t.unmatched("Mã đơn " + code.get() + " không tồn tại"); return; }
        Optional<ShipmentPayment> payment = payments.findByShipmentId(shipment.get().getId());
        if (payment.isEmpty()) { t.unmatched("Đơn " + code.get() + " chưa có khoản thanh toán (chưa hoàn thành)"); return; }
        ShipmentPayment p = payment.get();
        if (p.getStatus() == PaymentStatus.PAID) { t.unmatched("Đơn " + code.get() + " đã được thanh toán trước đó – có thể khách chuyển trùng"); return; }
        if (t.getAmount().compareTo(p.getAmount()) != 0) {
            t.unmatched("Số tiền " + vnd(t.getAmount()) + " khác số cần thanh toán " + vnd(p.getAmount()) + " của đơn " + code.get());
            return;
        }
        paymentService.markPaidByBankStatement(p.getId(), reference(t), null);
        t.matched(p.getId(), "Tự động khớp đơn " + code.get());
    }

    // ------------------------------------------------------------------ admin queue

    @Transactional(readOnly = true)
    public PageResponse<TransferView> list(BankTransfer.Status status, int page, int size) {
        var pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100), Sort.by(Sort.Direction.DESC, "receivedAt"));
        var rows = status == null ? transfers.findAll(pageable) : transfers.findByStatus(status, pageable);
        return PageResponse.of(rows, this::view);
    }

    @Transactional(readOnly = true)
    public long unmatchedCount() { return transfers.countByStatus(BankTransfer.Status.UNMATCHED); }

    /** Applies an unmatched transfer to an order. Less than the amount due is refused; more is allowed and noted. */
    @Transactional
    public TransferView match(UUID adminId, UUID id, String shipmentCode, String note) {
        BankTransfer t = unmatched(id);
        Shipment shipment = shipments.findByShipmentCode(shipmentCode == null ? "" : shipmentCode.trim().toUpperCase(Locale.ROOT))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn " + shipmentCode));
        ShipmentPayment p = payments.findByShipmentId(shipment.getId()).orElseThrow(() -> BusinessRuleException.conflict("PAYMENT_NOT_OPEN", "Đơn chưa có khoản thanh toán"));
        if (p.getStatus() == PaymentStatus.PAID) throw BusinessRuleException.conflict("PAYMENT_ALREADY_PAID", "Đơn đã được thanh toán");
        if (t.getAmount().compareTo(p.getAmount()) < 0)
            throw new BusinessRuleException(HttpStatus.UNPROCESSABLE_ENTITY, "TRANSFER_AMOUNT_TOO_LOW",
                    "Số tiền chuyển " + vnd(t.getAmount()) + " nhỏ hơn số cần thanh toán " + vnd(p.getAmount()));
        paymentService.markPaidByBankStatement(p.getId(), reference(t), adminId);
        String extra = t.getAmount().compareTo(p.getAmount()) > 0 ? " (thừa " + vnd(t.getAmount().subtract(p.getAmount())) + ", cần xử lý hoàn phần thừa)" : "";
        t.resolved(p.getId(), "Quản trị viên khớp với đơn " + shipment.getShipmentCode() + extra + (blank(note) ? "" : ": " + note.trim()), adminId, clock.instant());
        transfers.flush();
        audit.record(adminId, "BANK_TRANSFER_MATCHED", "BANK_TRANSFER", t.getId(), t.getProviderTxnId() + " -> " + shipment.getShipmentCode());
        return view(t);
    }

    @Transactional
    public TransferView ignore(UUID adminId, UUID id, String reason) {
        if (blank(reason)) throw new BusinessRuleException(HttpStatus.UNPROCESSABLE_ENTITY, "REASON_REQUIRED", "Cần nêu lý do");
        BankTransfer t = unmatched(id);
        t.ignored(reason.trim(), adminId, clock.instant());
        transfers.flush();
        audit.record(adminId, "BANK_TRANSFER_IGNORED", "BANK_TRANSFER", t.getId(), t.getProviderTxnId() + ": " + reason.trim());
        return view(t);
    }

    private BankTransfer unmatched(UUID id) {
        BankTransfer t = transfers.findByIdForUpdate(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy giao dịch"));
        if (t.getStatus() != BankTransfer.Status.UNMATCHED) throw BusinessRuleException.conflict("TRANSFER_ALREADY_HANDLED", "Giao dịch đã được xử lý");
        return t;
    }

    private TransferView view(BankTransfer t) {
        String code = t.getPaymentId() == null ? null : payments.findById(t.getPaymentId()).flatMap(p -> shipments.findById(p.getShipmentId())).map(Shipment::getShipmentCode).orElse(null);
        return new TransferView(t.getId(), t.getProviderTxnId(), t.getBank(), t.getAccountNumber(), t.getTransactionDate(), t.getAmount(), t.getContent(),
                t.getReferenceCode(), t.getStatus(), t.getPaymentId(), code, t.getNote(), t.getReceivedAt(), t.getResolvedAt());
    }

    private static String reference(BankTransfer t) { return "SePay " + (t.getReferenceCode() != null ? t.getReferenceCode() : t.getProviderTxnId()); }

    private static String str(Object v) { return v == null ? null : String.valueOf(v); }

    private static boolean blank(String v) { return v == null || v.isBlank(); }

    static String vnd(BigDecimal amount) { return NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(amount) + " đ"; }
}
