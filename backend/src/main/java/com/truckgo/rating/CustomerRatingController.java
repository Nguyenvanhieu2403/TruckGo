package com.truckgo.rating;

import com.truckgo.common.response.ApiResponse;
import com.truckgo.rating.dto.RatingDtos.RateDriverRequest;
import com.truckgo.rating.dto.RatingDtos.RatingView;
import com.truckgo.rating.dto.RatingDtos.ShipmentRatings;
import com.truckgo.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/customer/shipments/{shipmentId}/ratings")
@PreAuthorize("hasRole('CUSTOMER')")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Customer Rating", description = "Khách hàng đánh giá tài xế sau khi đơn hoàn thành")
public class CustomerRatingController {
    private final RatingService ratings;

    public CustomerRatingController(RatingService ratings) {
        this.ratings = ratings;
    }

    @GetMapping
    @Operation(summary = "Tài xế đã thực hiện đơn và đánh giá đã gửi")
    public ApiResponse<ShipmentRatings> list(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId, HttpServletRequest request) {
        return ApiResponse.success("Request completed successfully", ratings.forShipment(me.id(), shipmentId), request.getRequestURI());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Đánh giá một tài xế (1–5 sao, một lần mỗi đơn)")
    public ApiResponse<RatingView> rate(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId, @Valid @RequestBody RateDriverRequest body,
                                        HttpServletRequest request) {
        return ApiResponse.success("Rating submitted", ratings.rate(me.id(), shipmentId, body), request.getRequestURI());
    }
}
