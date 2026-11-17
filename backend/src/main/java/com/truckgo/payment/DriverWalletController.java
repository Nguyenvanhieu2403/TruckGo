package com.truckgo.payment;

import com.truckgo.common.response.ApiResponse;
import com.truckgo.common.response.PageResponse;
import com.truckgo.payment.dto.PaymentDtos.DriverPaymentView;
import com.truckgo.payment.dto.PaymentDtos.PayoutRequest;
import com.truckgo.payment.dto.PaymentDtos.PayoutView;
import com.truckgo.payment.dto.PaymentDtos.WalletEntryView;
import com.truckgo.payment.dto.PaymentDtos.WalletView;
import com.truckgo.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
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

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/driver")
@PreAuthorize("hasRole('DRIVER')")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Driver Wallet", description = "Thu tiền mặt, ví, rút tiền của tài xế")
public class DriverWalletController {
    private final PaymentService payments;
    private final WalletService wallets;

    public DriverWalletController(PaymentService payments, WalletService wallets) {
        this.payments = payments;
        this.wallets = wallets;
    }

    @GetMapping("/trips/{shipmentId}/payment")
    @Operation(summary = "Thanh toán của đơn và phần thu nhập của tôi")
    public ApiResponse<DriverPaymentView> payment(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId, HttpServletRequest request) {
        return ok(payments.driverView(me.id(), shipmentId), request);
    }

    @PostMapping("/trips/{shipmentId}/payment/cash")
    @Operation(summary = "Tài xế chính xác nhận đã thu đủ tiền mặt")
    public ApiResponse<DriverPaymentView> cash(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId, HttpServletRequest request) {
        return ApiResponse.success("Cash payment confirmed", payments.confirmCash(me.id(), shipmentId), request.getRequestURI());
    }

    @GetMapping("/wallet")
    @Operation(summary = "Số dư ví (dương: TruckGo nợ tài xế; âm: tài xế cần nộp hoa hồng)")
    public ApiResponse<WalletView> wallet(@AuthenticationPrincipal AuthenticatedUser me, HttpServletRequest request) {
        return ok(wallets.wallet(me.id()), request);
    }

    @GetMapping("/wallet/entries")
    @Operation(summary = "Sổ cái ví, mới nhất trước")
    public ApiResponse<PageResponse<WalletEntryView>> entries(@AuthenticationPrincipal AuthenticatedUser me, @RequestParam(defaultValue = "0") int page,
                                                              @RequestParam(defaultValue = "20") int size, HttpServletRequest request) {
        return ok(wallets.entries(me.id(), page, size), request);
    }

    @GetMapping("/wallet/payouts")
    @Operation(summary = "Các yêu cầu rút tiền")
    public ApiResponse<PageResponse<PayoutView>> payouts(@AuthenticationPrincipal AuthenticatedUser me, @RequestParam(defaultValue = "0") int page,
                                                         @RequestParam(defaultValue = "20") int size, HttpServletRequest request) {
        return ok(wallets.myPayouts(me.id(), page, size), request);
    }

    @PostMapping("/wallet/payouts")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Yêu cầu rút tiền (một yêu cầu chờ xử lý mỗi lúc)")
    public ApiResponse<PayoutView> requestPayout(@AuthenticationPrincipal AuthenticatedUser me, @Valid @RequestBody PayoutRequest body, HttpServletRequest request) {
        return ApiResponse.success("Payout requested", wallets.requestPayout(me.id(), body), request.getRequestURI());
    }

    @PostMapping("/wallet/payouts/{payoutId}/cancel")
    @Operation(summary = "Hủy yêu cầu rút tiền đang chờ")
    public ApiResponse<PayoutView> cancel(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID payoutId, HttpServletRequest request) {
        return ApiResponse.success("Payout cancelled", wallets.cancelPayout(me.id(), payoutId), request.getRequestURI());
    }

    private static <T> ApiResponse<T> ok(T data, HttpServletRequest request) {
        return ApiResponse.success("Request completed successfully", data, request.getRequestURI());
    }
}
