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
@Tag(name = "Online payment", description = "Thanh toán trực tuyến qua VNPay, MoMo, ZaloPay")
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
    @Operation(summary = "Bắt đầu thanh toán trực tuyến", description = "provider: VNPAY, MOMO hoặc ZALOPAY (mặc định cổng đầu tiên đang bật). Trả về URL để chuyển khách sang cổng.")
    public ApiResponse<OnlinePaymentService.StartResult> start(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId,
                                                               @org.springframework.web.bind.annotation.RequestParam(required = false) String provider, HttpServletRequest request) {
        return ApiResponse.success("Redirect to gateway", online.start(me.id(), shipmentId, request.getRemoteAddr(), provider), request.getRequestURI());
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

    /** MoMo IPN (JSON). MoMo expects HTTP 204 once the notification is accepted. */
    @PostMapping("/api/v1/payments/momo/ipn")
    @Operation(summary = "IPN của MoMo (ipnUrl)")
    public org.springframework.http.ResponseEntity<Void> momoIpn(@org.springframework.web.bind.annotation.RequestBody Map<String, Object> body) {
        online.handle("MOMO", flatten(body));
        return org.springframework.http.ResponseEntity.noContent().build();
    }

    @GetMapping("/api/v1/payments/momo/return")
    @Operation(summary = "Kết quả trả về từ MoMo (giao diện gọi)")
    public ApiResponse<OnlinePaymentService.Outcome> momoReturn(@RequestParam Map<String, String> params, HttpServletRequest request) {
        return ApiResponse.success("Request completed successfully", online.handle("MOMO", params), request.getRequestURI());
    }

    /** ZaloPay server callback: {data, mac, type}; answers {return_code, return_message} as ZaloPay requires. */
    @PostMapping("/api/v1/payments/zalopay/callback")
    @Operation(summary = "Callback của ZaloPay (callback_url)")
    public Map<String, Object> zaloPayCallback(@org.springframework.web.bind.annotation.RequestBody Map<String, Object> body) {
        OnlinePaymentService.Outcome outcome = online.handle("ZALOPAY", flatten(body));
        return switch (outcome.code()) {
            case "00", "02" -> Map.of("return_code", 1, "return_message", "success");
            case "97" -> Map.of("return_code", -1, "return_message", "mac not equal");
            default -> Map.of("return_code", 2, "return_message", outcome.message());
        };
    }

    @GetMapping("/api/v1/payments/zalopay/return")
    @Operation(summary = "Kết quả trả về từ ZaloPay (giao diện gọi)")
    public ApiResponse<OnlinePaymentService.Outcome> zaloPayReturn(@RequestParam Map<String, String> params, HttpServletRequest request) {
        return ApiResponse.success("Request completed successfully", online.handle("ZALOPAY", params), request.getRequestURI());
    }

    private static Map<String, String> flatten(Map<String, Object> body) {
        Map<String, String> out = new java.util.HashMap<>();
        body.forEach((k, v) -> { if (v != null) out.put(k, String.valueOf(v)); });
        return out;
    }
}
