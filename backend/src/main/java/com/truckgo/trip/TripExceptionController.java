package com.truckgo.trip;

import com.truckgo.common.response.ApiResponse;
import com.truckgo.security.AuthenticatedUser;
import com.truckgo.trip.dto.TripDtos.AdminCancelRequest;
import com.truckgo.trip.dto.TripDtos.CustomerTripView;
import com.truckgo.trip.dto.TripDtos.DeliveryFailedRequest;
import com.truckgo.trip.dto.TripDtos.DriverTripDetail;
import com.truckgo.trip.dto.TripDtos.FailureDecisionRequest;
import com.truckgo.trip.dto.TripDtos.HandoverRequest;
import com.truckgo.trip.dto.TripDtos.MilestoneRequest;
import com.truckgo.trip.dto.TripDtos.SkipStopRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Sprint 8: skipped stops, failed delivery and return, admin cancellation and driver handover. */
@RestController
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Trip exceptions", description = "Bỏ qua điểm dừng, giao thất bại, hoàn hàng, hủy và đổi tài xế khi đang chạy chuyến")
public class TripExceptionController {
    private static final MilestoneRequest EMPTY = new MilestoneRequest(null, null, null, null);
    private final TripTransitionService transitions;
    private final TripExceptionService exceptions;
    private final TripQueryService queries;

    public TripExceptionController(TripTransitionService transitions, TripExceptionService exceptions, TripQueryService queries) {
        this.transitions = transitions;
        this.exceptions = exceptions;
        this.queries = queries;
    }

    @PostMapping("/api/v1/driver/trips/{shipmentId}/stops/{stopId}/skip")
    @PreAuthorize("hasRole('DRIVER')")
    @Operation(summary = "Bỏ qua điểm dừng trung gian (bắt buộc lý do)")
    public ApiResponse<DriverTripDetail> skip(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId, @PathVariable UUID stopId,
                                              @Valid @RequestBody SkipStopRequest body, HttpServletRequest request) {
        transitions.skipStop(me.id(), shipmentId, stopId, body);
        return ApiResponse.success("Stop skipped", queries.driverDetail(me.id(), shipmentId), request.getRequestURI());
    }

    @PostMapping("/api/v1/driver/trips/{shipmentId}/delivery-failed")
    @PreAuthorize("hasRole('DRIVER')")
    @Operation(summary = "Giao hàng không thành công ở điểm cuối (IN_TRANSIT → DELIVERY_FAILED)", description = "Ảnh loại FAILED_DELIVERY_PHOTO tùy chọn.")
    public ApiResponse<DriverTripDetail> deliveryFailed(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId,
                                                        @Valid @RequestBody DeliveryFailedRequest body, HttpServletRequest request) {
        transitions.deliveryFailed(me.id(), shipmentId, body);
        return ApiResponse.success("Delivery failure recorded", queries.driverDetail(me.id(), shipmentId), request.getRequestURI());
    }

    @PostMapping("/api/v1/driver/trips/{shipmentId}/returned")
    @PreAuthorize("hasRole('DRIVER')")
    @Operation(summary = "Đã hoàn hàng về điểm lấy hàng (RETURNING → RETURNED)", description = "Ảnh loại RETURN_PHOTO tùy chọn.")
    public ApiResponse<DriverTripDetail> returned(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId,
                                                  @Valid @RequestBody(required = false) MilestoneRequest body, HttpServletRequest request) {
        transitions.returned(me.id(), shipmentId, body == null ? EMPTY : body);
        return ApiResponse.success("Goods returned", queries.driverDetail(me.id(), shipmentId), request.getRequestURI());
    }

    @PostMapping("/api/v1/customer/shipments/{shipmentId}/delivery-failure/decision")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Chọn giao lại hoặc hoàn hàng sau khi giao thất bại")
    public ApiResponse<CustomerTripView> customerDecision(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId,
                                                          @Valid @RequestBody FailureDecisionRequest body, HttpServletRequest request) {
        exceptions.customerDecision(me.id(), shipmentId, body.decision(), body.note());
        return ApiResponse.success("Decision recorded", queries.customerView(me.id(), shipmentId), request.getRequestURI());
    }

    @PostMapping("/api/v1/admin/trips/{shipmentId}/delivery-failure/decision")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "ADMIN chọn giao lại hoặc hoàn hàng")
    public ApiResponse<CustomerTripView> adminDecision(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId,
                                                       @Valid @RequestBody FailureDecisionRequest body, HttpServletRequest request) {
        exceptions.adminDecision(me.id(), shipmentId, body.decision(), body.note());
        return ApiResponse.success("Decision recorded", queries.adminView(shipmentId), request.getRequestURI());
    }

    @PostMapping("/api/v1/admin/trips/{shipmentId}/cancel")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "ADMIN hủy đơn đã phân công hoặc đang vận chuyển")
    public ApiResponse<CustomerTripView> cancel(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId,
                                                @Valid @RequestBody AdminCancelRequest body, HttpServletRequest request) {
        exceptions.adminCancel(me.id(), shipmentId, body.reason());
        return ApiResponse.success("Shipment cancelled", queries.adminView(shipmentId), request.getRequestURI());
    }

    @org.springframework.web.bind.annotation.GetMapping("/api/v1/admin/trips/{shipmentId}/handover-candidates")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Tài xế/xe có thể nhận tiếp chuyến")
    public ApiResponse<java.util.List<TripExceptionService.HandoverCandidate>> candidates(@PathVariable UUID shipmentId,
            @org.springframework.web.bind.annotation.RequestParam(required = false) String keyword, HttpServletRequest request) {
        return ApiResponse.success("Request completed successfully", exceptions.handoverCandidates(shipmentId, keyword), request.getRequestURI());
    }

    @PostMapping("/api/v1/admin/trips/{shipmentId}/handover")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "ADMIN chuyển chuyến đang chạy cho tài xế/xe khác")
    public ApiResponse<CustomerTripView> handover(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId,
                                                  @Valid @RequestBody HandoverRequest body, HttpServletRequest request) {
        exceptions.handover(me.id(), shipmentId, body.driverId(), body.vehicleId(), body.reason());
        return ApiResponse.success("Trip handed over", queries.adminView(shipmentId), request.getRequestURI());
    }
}
