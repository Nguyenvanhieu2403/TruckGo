package com.truckgo.rating.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class RatingDtos {
    private RatingDtos() { }

    public record RateDriverRequest(
            @NotNull(message = "Vui lòng chọn tài xế") UUID driverId,
            @NotNull(message = "Vui lòng chọn số sao") @Min(value = 1, message = "Số sao từ 1 đến 5") @Max(value = 5, message = "Số sao từ 1 đến 5") Integer stars,
            @Size(max = 500, message = "Nhận xét tối đa 500 ký tự") String comment) { }

    public record RatingView(UUID id, UUID driverId, int stars, String comment, Instant createdAt) { }

    /** A driver who carried the order, with the customer's rating if already given. */
    public record RateableDriver(UUID driverId, String fullName, String plateNumber, RatingView rating, boolean canRate) { }

    /** canRate is false (with reason) when the order is not completed or the window has closed. */
    public record ShipmentRatings(UUID shipmentId, String shipmentCode, Instant rateUntil, String closedReason, List<RateableDriver> drivers) { }

    /** A rating as the driver sees it: no customer identity. */
    public record ReceivedRating(UUID id, String shipmentCode, int stars, String comment, Instant createdAt) { }

    public record DriverRatingsView(long count, BigDecimal average, List<ReceivedRating> items, int page, int size, long totalElements, int totalPages) { }
}
