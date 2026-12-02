package com.truckgo.invoice;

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
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

@RestController
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "E-invoices", description = "Hóa đơn điện tử")
public class EInvoiceController {
    public record CancelRequest(@NotBlank(message = "Cần nêu lý do hủy") @Size(max = 500) String reason) { }

    private final EInvoiceService service;

    public EInvoiceController(EInvoiceService service) { this.service = service; }

    @GetMapping("/api/v1/customer/invoice-profile")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Thông tin xuất hóa đơn của tôi")
    public ApiResponse<EInvoiceService.ProfileView> profile(@AuthenticationPrincipal AuthenticatedUser me, HttpServletRequest request) {
        return ok(service.profile(me.id()).orElse(null), request);
    }

    @PutMapping("/api/v1/customer/invoice-profile")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Lưu thông tin xuất hóa đơn", description = "buyerType: PERSONAL hoặc COMPANY (cần tên, mã số thuế, địa chỉ). autoIssue: tự xuất khi thanh toán xong.")
    public ApiResponse<EInvoiceService.ProfileView> saveProfile(@AuthenticationPrincipal AuthenticatedUser me, @RequestBody EInvoiceService.ProfileView body, HttpServletRequest request) {
        return ok(service.saveProfile(me.id(), body), request);
    }

    @GetMapping("/api/v1/customer/shipments/{shipmentId}/invoice")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Hóa đơn của đơn hàng")
    public ApiResponse<EInvoiceService.OrderInvoice> forOrder(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId, HttpServletRequest request) {
        return ok(service.forOrder(me.id(), shipmentId), request);
    }

    @PostMapping("/api/v1/customer/shipments/{shipmentId}/invoice")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Yêu cầu xuất hóa đơn cho đơn đã thanh toán")
    public ApiResponse<EInvoiceService.OrderInvoice> request(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId, HttpServletRequest request) {
        return ok(service.request(me.id(), shipmentId), request);
    }

    @GetMapping("/api/v1/invoices/{id}/document")
    @PreAuthorize("hasAnyRole('CUSTOMER','ADMIN')")
    @Operation(summary = "Tệp hóa đơn (PDF của nhà cung cấp, hoặc trang HTML in được với bản giả lập)")
    public ResponseEntity<byte[]> document(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID id) {
        EInvoiceProvider.Document d = service.document(me, id);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(d.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename(d.fileName(), StandardCharsets.UTF_8).build().toString())
                .header("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'")
                .body(d.content());
    }

    @GetMapping("/api/v1/admin/invoices")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Danh sách hóa đơn", description = "status: PENDING, ISSUED, FAILED, CANCELLED")
    public ApiResponse<PageResponse<EInvoiceService.InvoiceView>> list(@RequestParam(required = false) EInvoice.Status status, @RequestParam(defaultValue = "0") int page,
                                                                      @RequestParam(defaultValue = "20") int size, HttpServletRequest request) {
        return ok(service.list(status, page, size), request);
    }

    @PostMapping("/api/v1/admin/invoices/{id}/retry")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Phát hành lại hóa đơn bị lỗi")
    public ApiResponse<EInvoiceService.InvoiceView> retry(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID id, HttpServletRequest request) {
        return ok(service.retry(me.id(), id), request);
    }

    @PostMapping("/api/v1/admin/invoices/{id}/cancel")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Hủy hóa đơn (khách có thể yêu cầu xuất lại)")
    public ApiResponse<EInvoiceService.InvoiceView> cancel(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID id, @Valid @RequestBody CancelRequest body,
                                                           HttpServletRequest request) {
        return ok(service.cancel(me.id(), id, body.reason()), request);
    }

    private static <T> ApiResponse<T> ok(T data, HttpServletRequest request) { return ApiResponse.success("Request completed successfully", data, request.getRequestURI()); }
}
