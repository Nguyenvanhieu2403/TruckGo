package com.truckgo.dispute;

import com.truckgo.common.response.ApiResponse;
import com.truckgo.common.response.PageResponse;
import com.truckgo.dispute.DisputeDtos.CreateDisputeRequest;
import com.truckgo.dispute.DisputeDtos.DisputeView;
import com.truckgo.dispute.DisputeDtos.RefundRequest;
import com.truckgo.dispute.DisputeDtos.ResolveDisputeRequest;
import com.truckgo.payment.RefundService;
import com.truckgo.security.AuthenticatedUser;
import com.truckgo.shipment.dto.ShipmentResponses.AttachmentResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

@RestController
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Disputes & refunds", description = "Khiếu nại đơn hàng và hoàn tiền")
public class DisputeController {
    private final DisputeService disputes;
    private final RefundService refunds;

    public DisputeController(DisputeService disputes, RefundService refunds) {
        this.disputes = disputes;
        this.refunds = refunds;
    }

    @PostMapping(value = "/api/v1/customer/shipments/{shipmentId}/disputes/photos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Tải ảnh minh chứng cho khiếu nại")
    public ResponseEntity<ApiResponse<AttachmentResponse>> uploadEvidence(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId,
                                                                          @RequestParam("file") MultipartFile file, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success("Photo uploaded", disputes.uploadEvidence(me.id(), shipmentId, file), request.getRequestURI()));
    }

    @PostMapping("/api/v1/customer/shipments/{shipmentId}/disputes")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Gửi khiếu nại cho đơn hàng")
    public ResponseEntity<ApiResponse<DisputeView>> create(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId,
                                                           @Valid @RequestBody CreateDisputeRequest body, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success("Dispute opened", disputes.create(me.id(), shipmentId, body), request.getRequestURI()));
    }

    @GetMapping("/api/v1/customer/shipments/{shipmentId}/disputes")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Khiếu nại của đơn hàng")
    public ApiResponse<List<DisputeView>> mine(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId, HttpServletRequest request) {
        return ApiResponse.success("Request completed successfully", disputes.forCustomer(me.id(), shipmentId), request.getRequestURI());
    }

    @GetMapping("/api/v1/admin/disputes")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Danh sách khiếu nại", description = "open=true: chỉ khiếu nại chưa xử lý (cũ nhất trước).")
    public ApiResponse<PageResponse<DisputeView>> list(@RequestParam(defaultValue = "true") boolean open, @RequestParam(defaultValue = "0") int page,
                                                       @RequestParam(defaultValue = "20") int size, HttpServletRequest request) {
        return ApiResponse.success("Request completed successfully", disputes.list(open, page, size), request.getRequestURI());
    }

    @GetMapping("/api/v1/admin/disputes/{disputeId}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<DisputeView> get(@PathVariable UUID disputeId, HttpServletRequest request) {
        return ApiResponse.success("Request completed successfully", disputes.get(disputeId), request.getRequestURI());
    }

    @PostMapping("/api/v1/admin/disputes/{disputeId}/review")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Tiếp nhận khiếu nại (OPEN → IN_REVIEW)")
    public ApiResponse<DisputeView> review(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID disputeId, HttpServletRequest request) {
        return ApiResponse.success("Dispute in review", disputes.startReview(me.id(), disputeId), request.getRequestURI());
    }

    @PostMapping("/api/v1/admin/disputes/{disputeId}/resolve")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Giải quyết hoặc từ chối khiếu nại, có thể kèm hoàn tiền")
    public ApiResponse<DisputeView> resolve(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID disputeId,
                                            @Valid @RequestBody ResolveDisputeRequest body, HttpServletRequest request) {
        return ApiResponse.success("Dispute closed", disputes.resolve(me.id(), disputeId, body), request.getRequestURI());
    }

    @GetMapping("/api/v1/admin/payments/{paymentId}/refunds")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<List<RefundService.RefundView>> paymentRefunds(@PathVariable UUID paymentId, HttpServletRequest request) {
        return ApiResponse.success("Request completed successfully", refunds.forPayment(paymentId), request.getRequestURI());
    }

    @PostMapping("/api/v1/admin/payments/{paymentId}/refunds")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Ghi nhận hoàn tiền cho khách", description = "Tiền đã được hoàn ngoài hệ thống (tiền mặt/chuyển khoản); tổng hoàn ≤ số đã trả.")
    public ApiResponse<RefundService.RefundView> refund(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID paymentId,
                                                        @Valid @RequestBody RefundRequest body, HttpServletRequest request) {
        return ApiResponse.success("Refund recorded", refunds.refund(me.id(), paymentId,
                new RefundService.RefundCommand(body.amount(), body.method(), body.reference(), body.reason(), body.driverDeduction())), request.getRequestURI());
    }

    @GetMapping("/api/v1/customer/shipments/{shipmentId}/refunds")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ApiResponse<List<RefundService.RefundView>> customerRefunds(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId, HttpServletRequest request) {
        disputes.forCustomer(me.id(), shipmentId); // ownership check
        return ApiResponse.success("Request completed successfully", refunds.forShipment(shipmentId), request.getRequestURI());
    }
}
