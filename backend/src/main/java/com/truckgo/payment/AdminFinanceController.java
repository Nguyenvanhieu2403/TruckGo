package com.truckgo.payment;

import com.truckgo.common.exception.BusinessRuleException;
import com.truckgo.common.response.ApiResponse;
import com.truckgo.common.response.PageResponse;
import com.truckgo.payment.dto.PaymentDtos.AdminPaymentView;
import com.truckgo.payment.dto.PaymentDtos.DriverBalance;
import com.truckgo.payment.dto.PaymentDtos.FinanceSummary;
import com.truckgo.payment.dto.PaymentDtos.LedgerRequest;
import com.truckgo.payment.dto.PaymentDtos.PayoutView;
import com.truckgo.payment.dto.PaymentDtos.ReasonRequest;
import com.truckgo.payment.dto.PaymentDtos.ReferenceRequest;
import com.truckgo.payment.dto.PaymentDtos.WalletEntryView;
import com.truckgo.payment.dto.PaymentDtos.WalletView;
import com.truckgo.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Admin Finance", description = "Xác nhận thanh toán, chi trả tài xế, đối soát")
public class AdminFinanceController {
    /** Report periods are calendar days in Vietnam. */
    static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final int MAX_PERIOD_DAYS = 366;

    private final PaymentService payments;
    private final WalletService wallets;
    private final FinanceReportService reports;
    private final Clock clock;

    public AdminFinanceController(PaymentService payments, WalletService wallets, FinanceReportService reports, Clock clock) {
        this.payments = payments;
        this.wallets = wallets;
        this.reports = reports;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ payments

    @GetMapping("/payments")
    @Operation(summary = "Khoản thanh toán (lọc theo trạng thái; AWAITING_CONFIRMATION = chờ xác nhận chuyển khoản)")
    public ApiResponse<PageResponse<AdminPaymentView>> payments(@RequestParam(required = false) PaymentStatus status, @RequestParam(defaultValue = "0") int page,
                                                                @RequestParam(defaultValue = "20") int size, HttpServletRequest request) {
        return ok(payments.list(status, page, size), request);
    }

    @PostMapping("/payments/{id}/confirm")
    @Operation(summary = "Xác nhận đã nhận chuyển khoản")
    public ApiResponse<AdminPaymentView> confirm(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID id, HttpServletRequest request) {
        return ok(payments.confirmTransfer(me.id(), id), request);
    }

    @PostMapping("/payments/{id}/reject")
    @Operation(summary = "Chưa nhận được chuyển khoản (khách báo lại)")
    public ApiResponse<AdminPaymentView> reject(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID id, @Valid @RequestBody ReasonRequest body,
                                                HttpServletRequest request) {
        return ok(payments.rejectTransfer(me.id(), id, body.reason()), request);
    }

    @PostMapping("/payments/{id}/cash")
    @Operation(summary = "Ghi nhận tài xế chính đã thu tiền mặt")
    public ApiResponse<AdminPaymentView> cash(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID id, HttpServletRequest request) {
        return ok(payments.recordCash(me.id(), id), request);
    }

    // ------------------------------------------------------------------ payouts

    @GetMapping("/payouts")
    @Operation(summary = "Yêu cầu rút tiền của tài xế")
    public ApiResponse<PageResponse<PayoutView>> payouts(@RequestParam(required = false) PayoutStatus status, @RequestParam(defaultValue = "0") int page,
                                                         @RequestParam(defaultValue = "20") int size, HttpServletRequest request) {
        return ok(wallets.payouts(status, page, size), request);
    }

    @PostMapping("/payouts/{id}/pay")
    @Operation(summary = "Đã chuyển tiền cho tài xế (ghi sổ cái)")
    public ApiResponse<PayoutView> pay(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID id, @Valid @RequestBody ReferenceRequest body,
                                       HttpServletRequest request) {
        return ok(wallets.pay(me.id(), id, body.reference()), request);
    }

    @PostMapping("/payouts/{id}/reject")
    @Operation(summary = "Từ chối yêu cầu rút tiền")
    public ApiResponse<PayoutView> rejectPayout(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID id, @Valid @RequestBody ReasonRequest body,
                                                HttpServletRequest request) {
        return ok(wallets.reject(me.id(), id, body.reason()), request);
    }

    // ------------------------------------------------------------------ reconciliation

    @GetMapping("/finance/summary")
    @Operation(summary = "Đối soát theo kỳ (ngày theo giờ Việt Nam, mặc định từ đầu tháng tới hôm nay)")
    public ApiResponse<FinanceSummary> summary(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                               HttpServletRequest request) {
        Instant[] period = period(from, to);
        return ok(reports.summary(period[0], period[1]), request);
    }

    @GetMapping("/finance/balances")
    @Operation(summary = "Số dư từng tài xế (owing=true: tài xế nợ hoa hồng; false: TruckGo nợ tài xế)")
    public ApiResponse<PageResponse<DriverBalance>> balances(@RequestParam(required = false) Boolean owing, @RequestParam(defaultValue = "0") int page,
                                                             @RequestParam(defaultValue = "20") int size, HttpServletRequest request) {
        return ok(reports.balances(owing, page, size), request);
    }

    @GetMapping("/finance/drivers/{driverId}/wallet")
    @Operation(summary = "Số dư ví của một tài xế")
    public ApiResponse<WalletView> driverWallet(@PathVariable UUID driverId, HttpServletRequest request) {
        return ok(wallets.walletOf(driverId), request);
    }

    @GetMapping("/finance/drivers/{driverId}/entries")
    @Operation(summary = "Sổ cái của một tài xế")
    public ApiResponse<PageResponse<WalletEntryView>> driverEntries(@PathVariable UUID driverId, @RequestParam(defaultValue = "0") int page,
                                                                    @RequestParam(defaultValue = "20") int size, HttpServletRequest request) {
        return ok(wallets.entriesOf(driverId, page, size), request);
    }

    @PostMapping("/finance/drivers/{driverId}/deposits")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Ghi nhận tài xế nộp tiền (thường là hoa hồng của đơn thu tiền mặt)")
    public ApiResponse<WalletEntryView> deposit(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID driverId, @Valid @RequestBody LedgerRequest body,
                                                HttpServletRequest request) {
        return ok(wallets.deposit(me.id(), driverId, body), request);
    }

    @PostMapping("/finance/drivers/{driverId}/adjustments")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Điều chỉnh số dư (±, bắt buộc ghi chú, có audit)")
    public ApiResponse<WalletEntryView> adjust(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID driverId, @Valid @RequestBody LedgerRequest body,
                                               HttpServletRequest request) {
        return ok(wallets.adjust(me.id(), driverId, body), request);
    }

    @GetMapping(value = "/finance/ledger.csv", produces = "text/csv")
    @Operation(summary = "Xuất sổ cái trong kỳ ra CSV")
    public ResponseEntity<byte[]> ledgerCsv(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        Instant[] period = period(from, to);
        byte[] body = reports.ledgerCsv(period[0], period[1]).getBytes(StandardCharsets.UTF_8);
        String name = "truckgo-so-cai-" + (from == null ? "" : from + "_") + (to == null ? LocalDate.now(clock.withZone(BUSINESS_ZONE)) : to) + ".csv";
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"")
                .body(body);
    }

    /** [from 00:00, to + 1 day 00:00) in Vietnam time; defaults to the current month so far. */
    Instant[] period(LocalDate from, LocalDate to) {
        LocalDate today = LocalDate.now(clock.withZone(BUSINESS_ZONE));
        LocalDate end = to == null ? today : to;
        LocalDate start = from == null ? end.withDayOfMonth(1) : from;
        if (start.isAfter(end)) throw new BusinessRuleException(HttpStatus.BAD_REQUEST, "INVALID_PERIOD", "Ngày bắt đầu phải trước ngày kết thúc");
        if (start.plusDays(MAX_PERIOD_DAYS).isBefore(end)) throw new BusinessRuleException(HttpStatus.BAD_REQUEST, "INVALID_PERIOD", "Kỳ đối soát tối đa 366 ngày");
        return new Instant[] { start.atStartOfDay(BUSINESS_ZONE).toInstant(), end.plusDays(1).atStartOfDay(BUSINESS_ZONE).toInstant() };
    }

    private static <T> ApiResponse<T> ok(T data, HttpServletRequest request) {
        return ApiResponse.success("Request completed successfully", data, request.getRequestURI());
    }
}
