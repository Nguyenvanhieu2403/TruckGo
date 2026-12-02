package com.truckgo.payment.online;

import com.truckgo.common.response.ApiResponse;
import com.truckgo.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@RestController
@Tag(name = "Online payment", description = "Thanh toán trực tuyến qua VNPay")
public class OnlinePaymentController {
    private final OnlinePaymentService online;

    public OnlinePaymentController(OnlinePaymentService online) { this.online = online; }

    @GetMapping("/api/v1/payments/online/options")
    @Operation(summary = "Thanh toán trực tuyến có đang bật không")
    public ApiResponse<OnlinePaymentService.Availability> options(HttpServletRequest request) {
        return ApiResponse.success("Request completed successfully", online.availability(), request.getRequestURI());
    }

    @PostMapping("/api/v1/customer/shipments/{shipmentId}/payment/online")
    @PreAuthorize("hasRole('CUSTOMER')")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Bắt đầu thanh toán VNPay", description = "Trả về URL để chuyển khách sang cổng VNPay.")
    public ApiResponse<OnlinePaymentService.StartResult> start(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId, HttpServletRequest request) {
        return ApiResponse.success("Redirect to gateway", online.start(me.id(), shipmentId, request.getRemoteAddr()), request.getRequestURI());
    }

    /** VNPay server-to-server notification. Answers in VNPay's {RspCode, Message} format. */
    @GetMapping("/api/v1/payments/vnpay/ipn")
    @Operation(summary = "IPN của VNPay (đăng ký URL này trong cổng VNPay)")
    public Map<String, String> ipn(@RequestParam Map<String, String> params) {
        OnlinePaymentService.Outcome outcome = online.handle(params);
        return Map.of("RspCode", outcome.code(), "Message", outcome.message());
    }

    /** The web app forwards VNPay's return query here to show the result (and to apply it if the IPN could not arrive). */
    @GetMapping("/api/v1/payments/vnpay/return")
    @Operation(summary = "Kết quả trả về từ VNPay (giao diện gọi)")
    public ApiResponse<OnlinePaymentService.Outcome> returned(@RequestParam Map<String, String> params, HttpServletRequest request) {
        return ApiResponse.success("Request completed successfully", online.handle(params), request.getRequestURI());
    }
}
