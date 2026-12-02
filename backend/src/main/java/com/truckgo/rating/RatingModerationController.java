package com.truckgo.rating;

import com.truckgo.common.response.ApiResponse;
import com.truckgo.common.response.PageResponse;
import com.truckgo.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Ratings", description = "Tài xế đánh giá khách hàng; quản trị viên kiểm duyệt đánh giá")
public class RatingModerationController {
    public record RateCustomerRequest(@NotNull(message = "Vui lòng chọn số sao") @Min(value = 1, message = "Số sao từ 1 đến 5") @Max(value = 5, message = "Số sao từ 1 đến 5") Integer stars,
                                      @Size(max = 500, message = "Nhận xét tối đa 500 ký tự") String comment) { }
    public record HideRequest(@NotBlank(message = "Vui lòng nhập lý do") @Size(max = 500, message = "Lý do tối đa 500 ký tự") String reason) { }

    private final CustomerRatingService service;

    public RatingModerationController(CustomerRatingService service) { this.service = service; }

    @GetMapping("/api/v1/driver/trips/{shipmentId}/customer-rating")
    @PreAuthorize("hasRole('DRIVER')")
    @Operation(summary = "Đánh giá khách hàng của chuyến (của tôi) và điểm trung bình của khách")
    public ApiResponse<CustomerRatingService.DriverSide> driverSide(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId, HttpServletRequest request) {
        return ApiResponse.success("Request completed successfully", service.driverSide(me.id(), shipmentId), request.getRequestURI());
    }

    @PostMapping("/api/v1/driver/trips/{shipmentId}/customer-rating")
    @PreAuthorize("hasRole('DRIVER')")
    @Operation(summary = "Đánh giá khách hàng sau khi hoàn thành chuyến")
    public ApiResponse<CustomerRatingService.CustomerRatingView> rate(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId,
                                                                     @Valid @RequestBody RateCustomerRequest body, HttpServletRequest request) {
        return ApiResponse.success("Customer rated", service.rate(me.id(), shipmentId, body.stars(), body.comment()), request.getRequestURI());
    }

    @GetMapping("/api/v1/admin/ratings")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Đánh giá tài xế (mới nhất trước)", description = "low=true: chỉ đánh giá 1–2 sao.")
    public ApiResponse<PageResponse<CustomerRatingService.AdminRatingView>> list(@RequestParam(defaultValue = "false") boolean low,
                                                                                  @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
                                                                                  HttpServletRequest request) {
        return ApiResponse.success("Request completed successfully", service.adminList(low, page, size), request.getRequestURI());
    }

    @PostMapping("/api/v1/admin/ratings/{ratingId}/hide")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Ẩn một đánh giá (không tính vào điểm trung bình)")
    public ApiResponse<Void> hide(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID ratingId, @Valid @RequestBody HideRequest body, HttpServletRequest request) {
        service.hide(me.id(), ratingId, body.reason());
        return ApiResponse.success("Rating hidden", null, request.getRequestURI());
    }

    @PostMapping("/api/v1/admin/ratings/{ratingId}/unhide")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Hiện lại đánh giá")
    public ApiResponse<Void> unhide(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID ratingId, HttpServletRequest request) {
        service.unhide(me.id(), ratingId);
        return ApiResponse.success("Rating visible", null, request.getRequestURI());
    }
}
