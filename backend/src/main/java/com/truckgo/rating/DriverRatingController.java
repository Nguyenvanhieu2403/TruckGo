package com.truckgo.rating;

import com.truckgo.common.response.ApiResponse;
import com.truckgo.rating.dto.RatingDtos.DriverRatingsView;
import com.truckgo.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/drivers/me/ratings")
@PreAuthorize("hasRole('DRIVER')")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Driver Rating", description = "Đánh giá tài xế nhận được")
public class DriverRatingController {
    private final RatingService ratings;

    public DriverRatingController(RatingService ratings) {
        this.ratings = ratings;
    }

    @GetMapping
    @Operation(summary = "Điểm trung bình và các đánh giá gần nhất (không lộ danh tính khách)")
    public ApiResponse<DriverRatingsView> received(@AuthenticationPrincipal AuthenticatedUser me, @RequestParam(defaultValue = "0") int page,
                                                   @RequestParam(defaultValue = "20") int size, HttpServletRequest request) {
        return ApiResponse.success("Request completed successfully", ratings.received(me.id(), page, size), request.getRequestURI());
    }
}
