package com.truckgo.rating;

import com.truckgo.common.exception.BusinessRuleException;
import com.truckgo.common.exception.ResourceNotFoundException;
import com.truckgo.driver.DriverProfile;
import com.truckgo.driver.DriverProfileRepository;
import com.truckgo.marketplace.AssignmentStatus;
import com.truckgo.marketplace.ShipmentAssignment;
import com.truckgo.marketplace.ShipmentAssignmentRepository;
import com.truckgo.notification.NotificationService;
import com.truckgo.notification.NotificationType;
import com.truckgo.rating.dto.RatingDtos.DriverRatingsView;
import com.truckgo.rating.dto.RatingDtos.RateDriverRequest;
import com.truckgo.rating.dto.RatingDtos.RateableDriver;
import com.truckgo.rating.dto.RatingDtos.RatingView;
import com.truckgo.rating.dto.RatingDtos.ReceivedRating;
import com.truckgo.rating.dto.RatingDtos.ShipmentRatings;
import com.truckgo.shipment.Shipment;
import com.truckgo.shipment.ShipmentRepository;
import com.truckgo.shipment.ShipmentStatus;
import com.truckgo.user.User;
import com.truckgo.user.UserRepository;
import com.truckgo.vehicle.Vehicle;
import com.truckgo.vehicle.VehicleRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Customer ratings of drivers. Only the owner of a COMPLETED order can rate, only drivers whose assignment on that order
 * FINISHED (a driver removed before the trip cannot be rated), once per driver and order, within {@code app.rating.window}
 * of completion. A unique constraint settles two submissions at once.
 */
@Service
public class RatingService {
    private static final Logger log = LoggerFactory.getLogger(RatingService.class);

    private final DriverRatingRepository ratings;
    private final ShipmentRepository shipments;
    private final ShipmentAssignmentRepository assignments;
    private final DriverProfileRepository drivers;
    private final UserRepository users;
    private final VehicleRepository vehicles;
    private final NotificationService notifications;
    private final Clock clock;
    private final Duration window;

    public RatingService(DriverRatingRepository ratings, ShipmentRepository shipments, ShipmentAssignmentRepository assignments, DriverProfileRepository drivers,
                         UserRepository users, VehicleRepository vehicles, NotificationService notifications, Clock clock,
                         @Value("${app.rating.window:30d}") Duration window) {
        this.ratings = ratings;
        this.shipments = shipments;
        this.assignments = assignments;
        this.drivers = drivers;
        this.users = users;
        this.vehicles = vehicles;
        this.notifications = notifications;
        this.clock = clock;
        this.window = window;
    }

    @Transactional(readOnly = true)
    public ShipmentRatings forShipment(UUID customerId, UUID shipmentId) {
        Shipment shipment = requireOwned(customerId, shipmentId);
        List<ShipmentAssignment> finished = finishedAssignments(shipmentId);
        Map<UUID, DriverRating> given = ratings.findByShipmentId(shipmentId).stream().collect(Collectors.toMap(DriverRating::getDriverId, Function.identity()));
        Map<UUID, DriverProfile> profiles = byId(drivers.findAllById(finished.stream().map(ShipmentAssignment::getDriverId).toList()), DriverProfile::getId);
        Map<UUID, User> driverUsers = byId(users.findAllById(profiles.values().stream().map(DriverProfile::getUserId).toList()), User::getId);
        Map<UUID, Vehicle> vehicleById = byId(vehicles.findAllById(finished.stream().map(ShipmentAssignment::getVehicleId).toList()), Vehicle::getId);

        String closedReason = closedReason(shipment);
        List<RateableDriver> list = finished.stream().map(a -> {
            DriverProfile profile = profiles.get(a.getDriverId());
            User user = profile == null ? null : driverUsers.get(profile.getUserId());
            Vehicle vehicle = vehicleById.get(a.getVehicleId());
            DriverRating rating = given.get(a.getDriverId());
            return new RateableDriver(a.getDriverId(), user == null ? null : user.getFullName(), vehicle == null ? null : vehicle.getPlateNumber(),
                    rating == null ? null : view(rating), rating == null && closedReason == null);
        }).toList();
        return new ShipmentRatings(shipmentId, shipment.getShipmentCode(), rateUntil(shipment), closedReason, list);
    }

    @Transactional
    public RatingView rate(UUID customerId, UUID shipmentId, RateDriverRequest request) {
        Shipment shipment = requireOwned(customerId, shipmentId);
        if (shipment.getStatus() != ShipmentStatus.COMPLETED)
            throw BusinessRuleException.conflict(RatingErrors.SHIPMENT_NOT_COMPLETED, "Chỉ đánh giá được sau khi đơn đã hoàn thành");
        Instant now = clock.instant();
        Instant until = rateUntil(shipment);
        if (until != null && now.isAfter(until))
            throw BusinessRuleException.conflict(RatingErrors.RATING_WINDOW_CLOSED, "Đã hết thời hạn đánh giá đơn này");
        boolean carried = finishedAssignments(shipmentId).stream().anyMatch(a -> a.getDriverId().equals(request.driverId()));
        if (!carried)
            throw new BusinessRuleException(HttpStatus.NOT_FOUND, RatingErrors.DRIVER_NOT_ON_SHIPMENT, "Tài xế không thực hiện đơn này");
        if (ratings.findByShipmentIdAndDriverId(shipmentId, request.driverId()).isPresent())
            throw BusinessRuleException.conflict(RatingErrors.ALREADY_RATED, "Bạn đã đánh giá tài xế này cho đơn này");

        String comment = request.comment() == null || request.comment().isBlank() ? null : request.comment().trim();
        DriverRating rating;
        try {
            rating = ratings.saveAndFlush(new DriverRating(shipmentId, request.driverId(), customerId, request.stars(), comment, now));
        } catch (DataIntegrityViolationException ex) {
            // Two submissions at once: the unique (shipment_id, driver_id) constraint lets only one through.
            throw BusinessRuleException.conflict(RatingErrors.ALREADY_RATED, "Bạn đã đánh giá tài xế này cho đơn này");
        }
        drivers.findById(request.driverId()).ifPresent(driver -> notifications.notify(driver.getUserId(), NotificationType.DRIVER_RATED,
                "Bạn nhận được đánh giá mới",
                "Đơn " + shipment.getShipmentCode() + ": " + rating.getStars() + "/5 sao" + (comment == null ? "." : " — \"" + comment + "\""),
                "SHIPMENT", shipmentId, "DRIVER_RATED:" + rating.getId()));
        log.info("Driver rated rating={} shipment={} driver={} stars={}", rating.getId(), shipmentId, request.driverId(), rating.getStars());
        return view(rating);
    }

    /** Ratings the signed-in driver received, newest first, without the customers' identity. */
    @Transactional(readOnly = true)
    public DriverRatingsView received(UUID driverUserId, int page, int size) {
        DriverProfile driver = drivers.findByUserId(driverUserId).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy hồ sơ tài xế"));
        RatingSummary summary = summary(driver.getId());
        Page<DriverRating> result = ratings.findByDriverIdAndHiddenFalseOrderByCreatedAtDesc(driver.getId(), PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100)));
        Map<UUID, String> codes = shipments.findAllById(result.getContent().stream().map(DriverRating::getShipmentId).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(Shipment::getId, Shipment::getShipmentCode));
        List<ReceivedRating> items = result.getContent().stream()
                .map(r -> new ReceivedRating(r.getId(), codes.get(r.getShipmentId()), r.getStars(), r.getComment(), r.getCreatedAt())).toList();
        return new DriverRatingsView(summary.count(), summary.average(), items, result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());
    }

    @Transactional(readOnly = true)
    public RatingSummary summary(UUID driverId) {
        return summaries(Set.of(driverId)).get(driverId);
    }

    /** Summary for every requested driver (empty summary when not rated yet). */
    @Transactional(readOnly = true)
    public Map<UUID, RatingSummary> summaries(Collection<UUID> driverIds) {
        Map<UUID, RatingSummary> result = new LinkedHashMap<>();
        driverIds.forEach(id -> result.put(id, RatingSummary.empty(id)));
        if (!driverIds.isEmpty()) ratings.summaries(driverIds).forEach(s -> result.put(s.driverId(), s));
        return result;
    }

    private Shipment requireOwned(UUID customerId, UUID shipmentId) {
        return shipments.findById(shipmentId).filter(s -> s.isOwnedBy(customerId))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn vận chuyển"));
    }

    /** One entry per driver who finished the order (a driver could in theory hold two slots). */
    private List<ShipmentAssignment> finishedAssignments(UUID shipmentId) {
        Map<UUID, ShipmentAssignment> byDriver = new LinkedHashMap<>();
        assignments.findByShipmentIdAndStatusOrderBySlotNoAsc(shipmentId, AssignmentStatus.FINISHED).forEach(a -> byDriver.putIfAbsent(a.getDriverId(), a));
        return List.copyOf(byDriver.values());
    }

    private Instant rateUntil(Shipment shipment) {
        return shipment.getCompletedAt() == null ? null : shipment.getCompletedAt().plus(window);
    }

    private String closedReason(Shipment shipment) {
        if (shipment.getStatus() != ShipmentStatus.COMPLETED) return RatingErrors.SHIPMENT_NOT_COMPLETED;
        Instant until = rateUntil(shipment);
        return until != null && clock.instant().isAfter(until) ? RatingErrors.RATING_WINDOW_CLOSED : null;
    }

    private static RatingView view(DriverRating r) {
        return new RatingView(r.getId(), r.getDriverId(), r.getStars(), r.getComment(), r.getCreatedAt());
    }

    private static <T> Map<UUID, T> byId(List<T> items, Function<T, UUID> id) {
        return items.stream().collect(Collectors.toMap(id, Function.identity(), (a, b) -> a));
    }
}
