package com.truckgo.trip;

import com.truckgo.common.response.ApiResponse;
import com.truckgo.common.response.PageResponse;
import com.truckgo.security.AuthenticatedUser;
import com.truckgo.shipment.AttachmentFileType;
import com.truckgo.shipment.ShipmentAttachmentService;
import com.truckgo.trip.VehicleLegService.DriverLegDetail;
import com.truckgo.trip.VehicleLegService.DriverLegSummary;
import com.truckgo.trip.VehicleLegService.VehiclesView;
import com.truckgo.trip.dto.TripDtos.ConfirmDeliveryRequest;
import com.truckgo.trip.dto.TripDtos.LocationAck;
import com.truckgo.trip.dto.TripDtos.LocationRequest;
import com.truckgo.trip.dto.TripDtos.MilestoneRequest;
import com.truckgo.trip.dto.TripDtos.PhotoView;
import com.truckgo.trip.dto.TripDtos.TrackingPoint;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

/** Per-vehicle trips of multi-vehicle orders: extra drivers, the customer and admins. */
@RestController
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Vehicle Legs", description = "Chuyến riêng của từng xe trong đơn nhiều xe")
public class VehicleLegController {
    private static final MilestoneRequest EMPTY = new MilestoneRequest(null, null, null, null);
    public record ReasonRequest(@NotBlank(message = "Cần nêu lý do") @Size(max = 500, message = "Tối đa 500 ký tự") String reason) { }

    private final VehicleLegService legs;

    public VehicleLegController(VehicleLegService legs) { this.legs = legs; }

    // ------------------------------------------------------------------ extra driver

    @GetMapping("/api/v1/driver/legs")
    @PreAuthorize("hasRole('DRIVER')")
    @Operation(summary = "Chuyến tôi chạy xe phụ trong đơn nhiều xe", description = "active=true: chưa được xác nhận")
    public ApiResponse<PageResponse<DriverLegSummary>> mine(@AuthenticationPrincipal AuthenticatedUser me, @RequestParam(defaultValue = "true") boolean active,
                                                            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size, HttpServletRequest request) {
        return ok(legs.myLegs(me.id(), active, page, size), request);
    }

    @GetMapping("/api/v1/driver/legs/{shipmentId}")
    @PreAuthorize("hasRole('DRIVER')")
    @Operation(summary = "Chuyến của xe tôi trong đơn")
    public ApiResponse<DriverLegDetail> detail(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId, HttpServletRequest request) {
        return ok(legs.detail(me.id(), shipmentId), request);
    }

    @PostMapping("/api/v1/driver/legs/{shipmentId}/{step}")
    @PreAuthorize("hasRole('DRIVER')")
    @Operation(summary = "Cập nhật mốc của xe", description = "step: arrived, pickup, start, deliver, tracking-pause, tracking-resume")
    public ApiResponse<DriverLegDetail> step(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId, @PathVariable String step,
                                             @Valid @RequestBody(required = false) MilestoneRequest body, HttpServletRequest request) {
        MilestoneRequest r = body == null ? EMPTY : body;
        DriverLegDetail d = switch (step) {
            case "arrived" -> legs.arrive(me.id(), shipmentId, r);
            case "pickup" -> legs.pickUp(me.id(), shipmentId, r);
            case "start" -> legs.start(me.id(), shipmentId, r);
            case "deliver" -> legs.deliver(me.id(), shipmentId, r);
            case "tracking-pause" -> legs.pause(me.id(), shipmentId, true);
            case "tracking-resume" -> legs.pause(me.id(), shipmentId, false);
            default -> throw new com.truckgo.common.exception.ResourceNotFoundException("Không có thao tác " + step);
        };
        return ok(d, request);
    }

    @PostMapping("/api/v1/driver/legs/{shipmentId}/location")
    @PreAuthorize("hasRole('DRIVER')")
    @Operation(summary = "Gửi vị trí GPS của xe")
    public ApiResponse<LocationAck> location(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId,
                                             @Valid @RequestBody LocationRequest body, HttpServletRequest request) {
        return ok(legs.location(me.id(), shipmentId, body), request);
    }

    @PostMapping(value = "/api/v1/driver/legs/{shipmentId}/photos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('DRIVER')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Ảnh bằng chứng của xe", description = "purpose: PICKUP_PHOTO, DELIVERY_PHOTO, INCIDENT_PHOTO")
    public ApiResponse<PhotoView> upload(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId,
                                         @RequestParam AttachmentFileType purpose, @RequestPart("file") MultipartFile file, HttpServletRequest request) {
        return ApiResponse.success("Photo uploaded", legs.uploadPhoto(me.id(), shipmentId, purpose, file), request.getRequestURI());
    }

    @GetMapping("/api/v1/driver/legs/{shipmentId}/photos/{attachmentId}/content")
    @PreAuthorize("hasRole('DRIVER')")
    @Operation(summary = "Nội dung ảnh")
    public ResponseEntity<InputStreamResource> photo(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId, @PathVariable UUID attachmentId) {
        ShipmentAttachmentService.Content content = legs.openPhoto(me.id(), shipmentId, attachmentId);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(content.contentType())).contentLength(content.size())
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(10)).cachePrivate())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename(content.fileName(), StandardCharsets.UTF_8).build().toString())
                .body(new InputStreamResource(content.stream()));
    }

    // ------------------------------------------------------------------ customer

    @GetMapping("/api/v1/customer/shipments/{shipmentId}/vehicles")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Tiến trình, vị trí và mã xác nhận của từng xe")
    public ApiResponse<VehiclesView> vehicles(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId, HttpServletRequest request) {
        return ok(legs.customerVehicles(me.id(), shipmentId), request);
    }

    @PostMapping("/api/v1/customer/shipments/{shipmentId}/vehicles/{legId}/confirm")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Xác nhận đã nhận hàng từ một xe (mã riêng của xe)")
    public ApiResponse<VehiclesView> confirm(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId, @PathVariable UUID legId,
                                             @Valid @RequestBody ConfirmDeliveryRequest body, HttpServletRequest request) {
        return ok(legs.confirm(me.id(), shipmentId, legId, body.otp(), body.note()), request);
    }

    @PostMapping("/api/v1/customer/shipments/{shipmentId}/vehicles/{legId}/otp/resend")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Gửi lại mã của một xe")
    public ApiResponse<VehiclesView> resend(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId, @PathVariable UUID legId, HttpServletRequest request) {
        return ok(legs.resend(me.id(), shipmentId, legId), request);
    }

    @GetMapping("/api/v1/customer/shipments/{shipmentId}/vehicles/{legId}/tracking/history")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Lịch sử hành trình của một xe")
    public ApiResponse<PageResponse<TrackingPoint>> customerHistory(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId, @PathVariable UUID legId,
                                                                    @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "200") int size, HttpServletRequest request) {
        legs.requireCustomerShipment(me.id(), shipmentId);
        return ok(legs.history(shipmentId, legId, page, size), request);
    }

    // ------------------------------------------------------------------ admin

    @GetMapping("/api/v1/admin/trips/{shipmentId}/vehicles")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Từng xe của đơn")
    public ApiResponse<VehiclesView> adminVehicles(@PathVariable UUID shipmentId, HttpServletRequest request) {
        return ok(legs.adminVehicles(shipmentId), request);
    }

    @PostMapping("/api/v1/admin/trips/{shipmentId}/vehicles/{legId}/force-confirm")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Xác nhận thay khách cho một xe (có lý do, ghi nhật ký)")
    public ApiResponse<VehiclesView> forceConfirm(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId, @PathVariable UUID legId,
                                                  @Valid @RequestBody ReasonRequest body, HttpServletRequest request) {
        return ok(legs.forceConfirm(me.id(), shipmentId, legId, body.reason()), request);
    }

    @GetMapping("/api/v1/admin/trips/{shipmentId}/vehicles/{legId}/tracking/history")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Lịch sử hành trình của một xe")
    public ApiResponse<PageResponse<TrackingPoint>> adminHistory(@PathVariable UUID shipmentId, @PathVariable UUID legId,
                                                                 @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "200") int size, HttpServletRequest request) {
        return ok(legs.history(shipmentId, legId, page, size), request);
    }

    private static <T> ApiResponse<T> ok(T data, HttpServletRequest request) { return ApiResponse.success("Request completed successfully", data, request.getRequestURI()); }
}
