package com.truckgo.rating;

import com.truckgo.admin.AdminAuditService;
import com.truckgo.common.exception.BusinessRuleException;
import com.truckgo.common.exception.ResourceNotFoundException;
import com.truckgo.common.response.PageResponse;
import com.truckgo.driver.DriverProfile;
import com.truckgo.driver.DriverProfileRepository;
import com.truckgo.marketplace.AssignmentStatus;
import com.truckgo.marketplace.ShipmentAssignmentRepository;
import com.truckgo.notification.NotificationService;
import com.truckgo.notification.NotificationType;
import com.truckgo.shipment.Shipment;
import com.truckgo.shipment.ShipmentRepository;
import com.truckgo.shipment.ShipmentStatus;
import com.truckgo.user.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Sprint 8: drivers rate the customer of an order they completed (same rules as customers rating drivers: once per
 * order and driver, within the rating window), and admins moderate driver reviews (hide/unhide with a reason).
 */
@Service
public class CustomerRatingService {
    public record Summary(long count, BigDecimal average) { }
    public record CustomerRatingView(UUID id, int stars, String comment, Instant createdAt) { }
    /** For the driver's trip screen: the rating they gave (if any), whether they still can, and the customer's average. */
    public record DriverSide(CustomerRatingView mine, boolean canRate, Instant rateUntil, Summary customer) { }
    public record AdminRatingView(UUID id, String shipmentCode, UUID driverId, String driverName, String customerName, int stars, String comment,
                                  boolean hidden, String hiddenReason, Instant createdAt) { }

    private final CustomerRatingRepository customerRatings;
    private final DriverRatingRepository driverRatings;
    private final ShipmentRepository shipments;
    private final ShipmentAssignmentRepository assignments;
    private final DriverProfileRepository drivers;
    private final UserRepository users;
    private final NotificationService notifications;
    private final AdminAuditService audit;
    private final Duration window;
    private final Clock clock;

    public CustomerRatingService(CustomerRatingRepository customerRatings, DriverRatingRepository driverRatings, ShipmentRepository shipments,
                                 ShipmentAssignmentRepository assignments, DriverProfileRepository drivers, UserRepository users,
                                 NotificationService notifications, AdminAuditService audit, @Value("${app.rating.window:30d}") Duration window, Clock clock) {
        this.customerRatings = customerRatings;
        this.driverRatings = driverRatings;
        this.shipments = shipments;
        this.assignments = assignments;
        this.drivers = drivers;
        this.users = users;
        this.notifications = notifications;
        this.audit = audit;
        this.window = window;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public DriverSide driverSide(UUID driverUserId, UUID shipmentId) {
        DriverProfile driver = driver(driverUserId);
        Shipment s = carried(driver, shipmentId);
        CustomerRatingView mine = customerRatings.findByShipmentIdAndDriverId(shipmentId, driver.getId()).map(CustomerRatingService::view).orElse(null);
        Instant until = s.getCompletedAt() == null ? null : s.getCompletedAt().plus(window);
        boolean can = mine == null && s.getStatus() == ShipmentStatus.COMPLETED && until != null && !clock.instant().isAfter(until);
        return new DriverSide(mine, can, until, summary(s.getCustomerId()));
    }

    @Transactional
    public CustomerRatingView rate(UUID driverUserId, UUID shipmentId, int stars, String comment) {
        DriverProfile driver = driver(driverUserId);
        Shipment s = carried(driver, shipmentId);
        if (s.getStatus() != ShipmentStatus.COMPLETED)
            throw BusinessRuleException.conflict(RatingErrors.SHIPMENT_NOT_COMPLETED, "Chỉ đánh giá được sau khi đơn đã hoàn thành");
        Instant until = s.getCompletedAt() == null ? null : s.getCompletedAt().plus(window);
        if (until != null && clock.instant().isAfter(until))
            throw BusinessRuleException.conflict(RatingErrors.RATING_WINDOW_CLOSED, "Đã hết thời hạn đánh giá đơn này");
        if (stars < 1 || stars > 5) throw new BusinessRuleException(HttpStatus.BAD_REQUEST, "INVALID_STARS", "Số sao từ 1 đến 5");
        String text = comment == null || comment.isBlank() ? null : comment.trim();
        CustomerRating saved;
        try {
            if (customerRatings.findByShipmentIdAndDriverId(shipmentId, driver.getId()).isPresent()) throw new DataIntegrityViolationException("dup");
            saved = customerRatings.saveAndFlush(new CustomerRating(shipmentId, s.getCustomerId(), driver.getId(), stars, text, clock.instant()));
        } catch (DataIntegrityViolationException ex) {
            throw BusinessRuleException.conflict(RatingErrors.ALREADY_RATED, "Bạn đã đánh giá khách hàng của đơn này");
        }
        return view(saved);
    }

    @Transactional(readOnly = true)
    public Summary summary(UUID customerId) {
        List<Object[]> rows = customerRatings.summary(customerId);
        Object[] row = rows.isEmpty() ? new Object[]{0L, null} : rows.get(0);
        long count = row[0] == null ? 0 : ((Number) row[0]).longValue();
        BigDecimal avg = row[1] == null ? null : BigDecimal.valueOf(((Number) row[1]).doubleValue()).setScale(1, RoundingMode.HALF_UP);
        return new Summary(count, avg);
    }

    // ------------------------------------------------------------------ admin moderation of driver reviews

    @Transactional(readOnly = true)
    public PageResponse<AdminRatingView> adminList(boolean lowOnly, int page, int size) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100));
        Page<DriverRating> result = lowOnly ? driverRatings.findByStarsLessThanEqualOrderByCreatedAtDesc(2, pageable) : driverRatings.findAllByOrderByCreatedAtDesc(pageable);
        var shipmentCodes = shipments.findAllById(result.getContent().stream().map(DriverRating::getShipmentId).toList()).stream()
                .collect(java.util.stream.Collectors.toMap(Shipment::getId, Shipment::getShipmentCode));
        var profiles = drivers.findAllById(result.getContent().stream().map(DriverRating::getDriverId).toList()).stream()
                .collect(java.util.stream.Collectors.toMap(DriverProfile::getId, DriverProfile::getUserId));
        var names = users.findAllById(java.util.stream.Stream.concat(profiles.values().stream(), result.getContent().stream().map(DriverRating::getCustomerId)).toList())
                .stream().collect(java.util.stream.Collectors.toMap(com.truckgo.user.User::getId, com.truckgo.user.User::getFullName));
        return PageResponse.of(result, r -> new AdminRatingView(r.getId(), shipmentCodes.get(r.getShipmentId()), r.getDriverId(),
                names.get(profiles.get(r.getDriverId())), names.get(r.getCustomerId()), r.getStars(), r.getComment(), r.isHidden(), r.getHiddenReason(), r.getCreatedAt()));
    }

    @Transactional
    public void hide(UUID adminId, UUID ratingId, String reason) {
        DriverRating r = driverRatings.findById(ratingId).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đánh giá"));
        r.hide(reason.trim(), adminId, clock.instant());
        driverRatings.flush();
        audit.record(adminId, "RATING_HIDDEN", "DRIVER_RATING", ratingId, reason.trim());
        notifications.notify(r.getCustomerId(), NotificationType.DISPUTE_UPDATED, "Một đánh giá của bạn đã bị ẩn",
                "Đánh giá tài xế của bạn đã bị ẩn vì: " + reason.trim(), "SHIPMENT", r.getShipmentId());
    }

    @Transactional
    public void unhide(UUID adminId, UUID ratingId) {
        DriverRating r = driverRatings.findById(ratingId).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đánh giá"));
        r.unhide();
        driverRatings.flush();
        audit.record(adminId, "RATING_UNHIDDEN", "DRIVER_RATING", ratingId, null);
    }

    private DriverProfile driver(UUID userId) {
        return drivers.findByUserId(userId).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy hồ sơ tài xế"));
    }

    private Shipment carried(DriverProfile driver, UUID shipmentId) {
        Shipment s = shipments.findById(shipmentId).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chuyến vận chuyển"));
        boolean onIt = driver.getId().equals(s.getAssignedDriverId())
                || assignments.findByShipmentIdAndStatusOrderBySlotNoAsc(shipmentId, AssignmentStatus.FINISHED).stream().anyMatch(a -> a.getDriverId().equals(driver.getId()));
        if (!onIt) throw new ResourceNotFoundException("Không tìm thấy chuyến vận chuyển");
        return s;
    }

    private static CustomerRatingView view(CustomerRating r) { return new CustomerRatingView(r.getId(), r.getStars(), r.getComment(), r.getCreatedAt()); }
}
