package com.truckgo.payment;

import com.truckgo.common.response.ApiResponse;
import com.truckgo.payment.dto.PaymentDtos.PaymentView;
import com.truckgo.payment.dto.PaymentDtos.ReportTransferRequest;
import com.truckgo.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/customer/shipments/{shipmentId}/payment")
@PreAuthorize("hasRole('CUSTOMER')")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Customer Payment", description = "Thanh toán đơn đã hoàn thành")
public class CustomerPaymentController {
    private final PaymentService payments;

    public CustomerPaymentController(PaymentService payments) {
        this.payments = payments;
    }

    @GetMapping
    @Operation(summary = "Khoản thanh toán của đơn (số tiền, trạng thái, thông tin chuyển khoản)")
    public ApiResponse<PaymentView> get(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId, HttpServletRequest request) {
        return ApiResponse.success("Request completed successfully", payments.customerView(me.id(), shipmentId), request.getRequestURI());
    }

    @PostMapping("/transfer")
    @Operation(summary = "Báo đã chuyển khoản (chờ quản trị viên xác nhận)")
    public ApiResponse<PaymentView> transfer(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId,
                                             @Valid @RequestBody ReportTransferRequest body, HttpServletRequest request) {
        return ApiResponse.success("Transfer reported", payments.reportTransfer(me.id(), shipmentId, body.reference()), request.getRequestURI());
    }
}
