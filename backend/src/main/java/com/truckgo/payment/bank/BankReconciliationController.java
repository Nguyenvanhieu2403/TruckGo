package com.truckgo.payment.bank;

import com.truckgo.common.response.ApiResponse;
import com.truckgo.common.response.PageResponse;
import com.truckgo.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@RestController
@Tag(name = "Bank reconciliation", description = "Đối soát chuyển khoản tự động qua SePay")
public class BankReconciliationController {
    public record MatchRequest(@NotBlank(message = "Nhập mã đơn") @Size(max = 40) String shipmentCode, @Size(max = 300) String note) { }
    public record IgnoreRequest(@NotBlank(message = "Cần nêu lý do") @Size(max = 300) String reason) { }
    public record QueueSummary(boolean enabled, long unmatched) { }

    private final BankReconciliationService service;

    public BankReconciliationController(BankReconciliationService service) { this.service = service; }

    /** SePay webhook. Answers {"success": true} once stored (also for duplicates) so SePay does not retry. */
    @PostMapping("/api/v1/payments/sepay/webhook")
    @Operation(summary = "Webhook SePay (đăng ký URL này trong SePay, chứng thực bằng API key)")
    public Map<String, Object> webhook(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization, @RequestBody Map<String, Object> body) {
        service.authenticate(authorization);
        service.receive(body);
        return Map.of("success", true);
    }

    @GetMapping("/api/v1/admin/finance/bank-transfers")
    @PreAuthorize("hasRole('ADMIN')")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Giao dịch ngân hàng nhận qua SePay", description = "status: UNMATCHED (chờ xử lý), MATCHED, RESOLVED, IGNORED; bỏ trống = tất cả")
    public ApiResponse<PageResponse<BankReconciliationService.TransferView>> list(@RequestParam(required = false) BankTransfer.Status status,
                                                                                  @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
                                                                                  HttpServletRequest request) {
        return ok(service.list(status, page, size), request);
    }

    @GetMapping("/api/v1/admin/finance/bank-transfers/summary")
    @PreAuthorize("hasRole('ADMIN')")
    @SecurityRequirement(name = "bearerAuth")
    public ApiResponse<QueueSummary> summary(HttpServletRequest request) {
        return ok(new QueueSummary(service.enabled(), service.unmatchedCount()), request);
    }

    @PostMapping("/api/v1/admin/finance/bank-transfers/{id}/match")
    @PreAuthorize("hasRole('ADMIN')")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Khớp giao dịch với một đơn (ghi nhận đã thanh toán)")
    public ApiResponse<BankReconciliationService.TransferView> match(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID id,
                                                                     @Valid @RequestBody MatchRequest body, HttpServletRequest request) {
        return ok(service.match(me.id(), id, body.shipmentCode(), body.note()), request);
    }

    @PostMapping("/api/v1/admin/finance/bank-transfers/{id}/ignore")
    @PreAuthorize("hasRole('ADMIN')")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Bỏ qua giao dịch (không phải tiền đơn hàng)")
    public ApiResponse<BankReconciliationService.TransferView> ignore(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID id,
                                                                      @Valid @RequestBody IgnoreRequest body, HttpServletRequest request) {
        return ok(service.ignore(me.id(), id, body.reason()), request);
    }

    private static <T> ApiResponse<T> ok(T data, HttpServletRequest request) { return ApiResponse.success("Request completed successfully", data, request.getRequestURI()); }
}
