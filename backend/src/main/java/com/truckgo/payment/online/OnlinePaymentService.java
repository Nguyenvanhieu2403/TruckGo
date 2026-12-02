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

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Online payment through VNPay (sandbox or production by configuration).
 * <ul>
 *   <li>{@link #start} records a PENDING attempt and returns the signed VNPay URL to redirect the customer to.</li>
 *   <li>{@link #handle} processes VNPay's answer (IPN server-to-server, or the browser return as a fallback when the IPN
 *   cannot reach this server, e.g. locally): signature, merchant code, reference and amount are verified; the outcome is
 *   applied once (row lock on the attempt; the payment settles idempotently).</li>
 *   <li>Card data never touches TruckGo; only VNPay's references are stored.</li>
 * </ul>
 */
@Service
public class OnlinePaymentService {
    private static final Logger log = LoggerFactory.getLogger(OnlinePaymentService.class);
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter VNP_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(VN);
    private static final String PROVIDER = "VNPAY";

    public record StartResult(String redirectUrl, String txnRef) { }
    /** code/message follow VNPay's IPN contract ("00" confirmed, "01" not found, "02" already processed, "04" bad amount, "97" bad signature). */
    public record Outcome(String code, String message, boolean paid, UUID shipmentId) { }
    public record Availability(boolean enabled, String provider) { }

    private final OnlinePaymentProperties properties;
    private final PaymentTransactionRepository transactions;
    private final ShipmentPaymentRepository payments;
    private final ShipmentRepository shipments;
    private final PaymentService paymentService;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public OnlinePaymentService(OnlinePaymentProperties properties, PaymentTransactionRepository transactions, ShipmentPaymentRepository payments,
                                ShipmentRepository shipments, PaymentService paymentService, Clock clock) {
        this.properties = properties;
        this.transactions = transactions;
        this.payments = payments;
        this.shipments = shipments;
        this.paymentService = paymentService;
        this.clock = clock;
    }

    public Availability availability() {
        boolean on = properties.vnpay() && notBlank(properties.tmnCode()) && notBlank(properties.hashSecret()) && notBlank(properties.returnUrl());
        return new Availability(on, on ? PROVIDER : null);
    }

    @Transactional
    public StartResult start(UUID customerId, UUID shipmentId, String clientIp) {
        if (!availability().enabled())
            throw new BusinessRuleException(HttpStatus.SERVICE_UNAVAILABLE, "ONLINE_PAYMENT_DISABLED", "Thanh toán trực tuyến chưa được bật");
        Shipment shipment = shipments.findById(shipmentId).filter(s -> s.isOwnedBy(customerId)).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn hàng"));
        ShipmentPayment payment = payments.findByShipmentIdForUpdate(shipmentId).orElseThrow(() -> new ResourceNotFoundException("Đơn chưa có khoản thanh toán"));
        if (payment.getStatus() != PaymentStatus.PENDING)
            throw BusinessRuleException.conflict("PAYMENT_NOT_PENDING", payment.getStatus() == PaymentStatus.PAID ? "Đơn đã được thanh toán" : "Đang chờ xác nhận chuyển khoản");
        Instant now = clock.instant();
        String txnRef = shipment.getShipmentCode().replaceAll("[^A-Za-z0-9]", "") + now.getEpochSecond() % 1_000_000 + String.format("%04d", random.nextInt(10_000));
        if (txnRef.length() > 34) txnRef = txnRef.substring(txnRef.length() - 34);
        transactions.save(new PaymentTransaction(payment.getId(), PROVIDER, txnRef, payment.getAmount(), now));
        Map<String, String> p = new LinkedHashMap<>();
        p.put("vnp_Version", "2.1.0");
        p.put("vnp_Command", "pay");
        p.put("vnp_TmnCode", properties.tmnCode().trim());
        p.put("vnp_Amount", payment.getAmount().multiply(BigDecimal.valueOf(100)).toBigInteger().toString());
        p.put("vnp_CurrCode", "VND");
        p.put("vnp_TxnRef", txnRef);
        p.put("vnp_OrderInfo", "Thanh toan don " + shipment.getShipmentCode());
        p.put("vnp_OrderType", "other");
        p.put("vnp_Locale", "vn");
        p.put("vnp_ReturnUrl", properties.returnUrl().trim());
        p.put("vnp_IpAddr", clientIp == null || clientIp.isBlank() ? "127.0.0.1" : clientIp);
        p.put("vnp_CreateDate", VNP_TIME.format(now));
        p.put("vnp_ExpireDate", VNP_TIME.format(now.plus(properties.expireAfter())));
        String query = VnPaySigner.query(p);
        String url = properties.payUrl() + "?" + query + "&vnp_SecureHash=" + VnPaySigner.sign(properties.hashSecret(), p);
        log.info("Online payment started payment={} txnRef={}", payment.getId(), txnRef);
        return new StartResult(url, txnRef);
    }

    @Transactional
    public Outcome handle(Map<String, String> params) {
        if (!properties.vnpay() || !VnPaySigner.verify(properties.hashSecret(), params)) return new Outcome("97", "Invalid signature", false, null);
        if (!properties.tmnCode().trim().equals(params.get("vnp_TmnCode"))) return new Outcome("97", "Invalid merchant", false, null);
        PaymentTransaction txn = transactions.findForUpdate(PROVIDER, params.getOrDefault("vnp_TxnRef", "")).orElse(null);
        if (txn == null) return new Outcome("01", "Order not found", false, null);
        UUID shipmentId = payments.findById(txn.getPaymentId()).map(ShipmentPayment::getShipmentId).orElse(null);
        String amount = txn.getAmount().multiply(BigDecimal.valueOf(100)).toBigInteger().toString();
        if (!amount.equals(params.get("vnp_Amount"))) return new Outcome("04", "Invalid amount", false, shipmentId);
        if (txn.getStatus() != PaymentTransaction.Status.PENDING)
            return new Outcome("02", "Order already confirmed", txn.getStatus() == PaymentTransaction.Status.SUCCEEDED, shipmentId);
        boolean success = "00".equals(params.get("vnp_ResponseCode")) && "00".equals(params.getOrDefault("vnp_TransactionStatus", "00"));
        txn.complete(success, params.get("vnp_TransactionNo"), params.get("vnp_ResponseCode"), params.get("vnp_BankCode"), clock.instant());
        transactions.flush();
        if (success) paymentService.markPaidOnline(txn.getPaymentId(), "VNPAY " + params.get("vnp_TransactionNo"));
        log.info("Online payment result txnRef={} success={} code={}", txn.getTxnRef(), success, params.get("vnp_ResponseCode"));
        return new Outcome("00", "Confirm Success", success, shipmentId);
    }

    private static boolean notBlank(String v) { return v != null && !v.isBlank(); }
}
