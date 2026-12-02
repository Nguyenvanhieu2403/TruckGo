package com.truckgo.trip;

import com.truckgo.admin.AdminAuditService;
import com.truckgo.common.exception.ResourceNotFoundException;
import com.truckgo.driver.DriverProfileRepository;
import com.truckgo.marketplace.AssignmentService;
import com.truckgo.notification.NotificationService;
import com.truckgo.notification.NotificationType;
import com.truckgo.shipment.Shipment;
import com.truckgo.shipment.ShipmentCancelledEvent;
import com.truckgo.shipment.ShipmentRepository;
import com.truckgo.shipment.ShipmentStatus;
import com.truckgo.shipment.ShipmentStatusHistory;
import com.truckgo.shipment.ShipmentStatusHistoryRepository;
import com.truckgo.trip.dto.TripDtos.FailureDecision;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Decisions about a trip that is already on the road (Sprint 8):
 * <ul>
 *   <li>after a failed delivery the customer (or an admin) chooses to retry the last stop or to have the goods returned;</li>
 *   <li>an admin can cancel an assigned order or a trip in progress (goods loaded, failed delivery, returning);</li>
 *   <li>an admin can hand the trip over to another driver and vehicle.</li>
 * </ul>
 * Every change is recorded in the status history; admin actions also go to the audit log.
 */
@Service
public class TripExceptionService {
    private static final Logger log = LoggerFactory.getLogger(TripExceptionService.class);

    private final ShipmentRepository shipments;
    private final ShipmentStatusHistoryRepository statusHistory;
    private final DriverProfileRepository drivers;
    private final com.truckgo.user.UserRepository users;
    private final com.truckgo.vehicle.VehicleRepository vehicles;
    private final AssignmentService assignments;
    private final TrackingService tracking;
    private final NotificationService notifications;
    private final TripEventHub events;
    private final AdminAuditService audit;
    private final ApplicationEventPublisher publisher;
    private final Clock clock;

    public TripExceptionService(ShipmentRepository shipments, ShipmentStatusHistoryRepository statusHistory, DriverProfileRepository drivers,
                                com.truckgo.user.UserRepository users, com.truckgo.vehicle.VehicleRepository vehicles,
                                AssignmentService assignments, TrackingService tracking, NotificationService notifications, TripEventHub events,
                                AdminAuditService audit, ApplicationEventPublisher publisher, Clock clock) {
        this.shipments = shipments;
        this.statusHistory = statusHistory;
        this.drivers = drivers;
        this.users = users;
        this.vehicles = vehicles;
        this.assignments = assignments;
        this.tracking = tracking;
        this.notifications = notifications;
        this.events = events;
        this.audit = audit;
        this.publisher = publisher;
        this.clock = clock;
    }

    @Transactional
    public void customerDecision(UUID customerId, UUID shipmentId, FailureDecision decision, String note) {
        Shipment s = shipments.findByIdForUpdate(shipmentId).filter(x -> x.isOwnedBy(customerId))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chuyến vận chuyển"));
        decide(s, customerId, decision, note, "Khách hàng");
    }

    @Transactional
    public void adminDecision(UUID adminId, UUID shipmentId, FailureDecision decision, String note) {
        Shipment s = lockAssigned(shipmentId);
        decide(s, adminId, decision, note, "Quản trị viên");
        audit.record(adminId, "TRIP_FAILURE_" + decision, "SHIPMENT", shipmentId, s.getShipmentCode() + (clean(note) == null ? "" : ": " + clean(note)));
    }

    private void decide(Shipment s, UUID actor, FailureDecision decision, String note, String who) {
        if (s.getStatus() != ShipmentStatus.DELIVERY_FAILED) throw TripErrors.status(ShipmentStatus.DELIVERY_FAILED.name(), s.getStatus());
        ShipmentStatus previous = s.getStatus();
        String why;
        if (decision == FailureDecision.RETRY) {
            s.retryDelivery();
            why = who + " yêu cầu giao lại";
        } else {
            s.markReturning(clock.instant());
            why = who + " yêu cầu hoàn hàng về điểm lấy hàng";
        }
        shipments.flush();
        statusHistory.save(new ShipmentStatusHistory(s.getId(), previous, s.getStatus(), actor, clean(note) == null ? why : why + ": " + clean(note)));
        notifyDriver(s, "Đơn " + s.getShipmentCode() + ": " + (decision == FailureDecision.RETRY ? "giao lại" : "hoàn hàng"),
                why + (clean(note) == null ? "." : ". Ghi chú: " + clean(note)));
        if (!s.isOwnedBy(actor))
            notifications.notify(s.getCustomerId(), NotificationType.TRIP_STATUS_CHANGED, "Đơn " + s.getShipmentCode() + " đã được xử lý", why + ".", "SHIPMENT", s.getId());
        events.publishStatus(s);
        log.info("Failed delivery decided shipment={} decision={} by={}", s.getId(), decision, actor);
    }

    /** Admin cancellation of an assigned order or a trip in progress. Drivers are released (and told by the release); tracking stops. */
    @Transactional
    public void adminCancel(UUID adminId, UUID shipmentId, String reason) {
        Shipment s = lockAssigned(shipmentId);
        if (s.getStatus() != ShipmentStatus.ASSIGNED && !s.getStatus().isTripInProgress())
            throw TripErrors.status("ASSIGNED/đang vận chuyển", s.getStatus());
        ShipmentStatus previous = s.getStatus();
        Instant now = clock.instant();
        String why = reason.trim();
        s.markCancelled(now, "Quản trị viên hủy: " + why);
        shipments.flush();
        statusHistory.save(new ShipmentStatusHistory(s.getId(), previous, ShipmentStatus.CANCELLED, adminId, "Quản trị viên hủy đơn: " + why));
        tracking.endSession(s.getId(), now);
        publisher.publishEvent(new ShipmentCancelledEvent(s.getId(), s.getCustomerId(), s.getShipmentCode(), why, adminId));
        notifications.notify(s.getCustomerId(), NotificationType.TRIP_STATUS_CHANGED, "Đơn " + s.getShipmentCode() + " đã bị hủy",
                "Quản trị viên đã hủy đơn " + s.getShipmentCode() + ". Lý do: " + why, "SHIPMENT", s.getId());
        audit.record(adminId, "SHIPMENT_CANCELLED_BY_ADMIN", "SHIPMENT", s.getId(), s.getShipmentCode() + " from " + previous + ": " + why);
        events.publishStatus(s);
        log.info("Shipment cancelled by admin shipment={} from={}", s.getId(), previous);
    }

    @Transactional
    public void handover(UUID adminId, UUID shipmentId, UUID driverId, UUID vehicleId, String reason) {
        Shipment s = lockAssigned(shipmentId);
        UUID previousDriver = s.getAssignedDriverId();
        assignments.handover(s, driverId, vehicleId, AssignmentService.Actor.user(adminId), reason.trim());
        statusHistory.save(new ShipmentStatusHistory(s.getId(), s.getStatus(), s.getStatus(), adminId, "Chuyển tài xế giữa chuyến: " + reason.trim()));
        audit.record(adminId, "TRIP_HANDOVER", "SHIPMENT", s.getId(), s.getShipmentCode() + " " + previousDriver + " -> " + driverId + ": " + reason.trim());
        events.publishStatus(s);
    }

    public record HandoverCandidate(UUID driverId, String driverName, String phone, List<VehicleOption> vehicles) { }
    public record VehicleOption(UUID vehicleId, String plateNumber, String vehicleType, Integer maxPayloadKg) { }

    /** Approved, active drivers other than the current one, with their approved vehicles (eligibility is checked on submit). */
    @Transactional(readOnly = true)
    public List<HandoverCandidate> handoverCandidates(UUID shipmentId, String keyword) {
        Shipment s = shipments.findById(shipmentId).filter(Shipment::isAssigned).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chuyến vận chuyển"));
        var page = drivers.findByVerificationStatus(com.truckgo.common.domain.VerificationStatus.APPROVED, org.springframework.data.domain.PageRequest.of(0, 500));
        List<com.truckgo.driver.DriverProfile> list = page.getContent().stream().filter(d -> !d.getId().equals(s.getAssignedDriverId())).toList();
        var userMap = users.findAllById(list.stream().map(com.truckgo.driver.DriverProfile::getUserId).toList()).stream()
                .collect(java.util.stream.Collectors.toMap(com.truckgo.user.User::getId, u -> u));
        var vehicleMap = vehicles.findByDriverIdInAndVerificationStatus(list.stream().map(com.truckgo.driver.DriverProfile::getId).toList(),
                com.truckgo.common.domain.VerificationStatus.APPROVED).stream().collect(java.util.stream.Collectors.groupingBy(com.truckgo.vehicle.Vehicle::getDriverId));
        String q = keyword == null ? "" : keyword.trim().toLowerCase(java.util.Locale.ROOT);
        return list.stream().map(d -> {
                    var u = userMap.get(d.getUserId());
                    if (u == null || u.getStatus() != com.truckgo.user.UserStatus.ACTIVE) return null;
                    var vs = vehicleMap.getOrDefault(d.getId(), List.of());
                    if (vs.isEmpty()) return null;
                    if (!q.isEmpty() && !(u.getFullName().toLowerCase(java.util.Locale.ROOT).contains(q) || (u.getPhone() != null && u.getPhone().contains(q))
                            || vs.stream().anyMatch(v -> v.getPlateNumber().toLowerCase(java.util.Locale.ROOT).contains(q)))) return null;
                    return new HandoverCandidate(d.getId(), u.getFullName(), u.getPhone(),
                            vs.stream().map(v -> new VehicleOption(v.getId(), v.getPlateNumber(), v.getVehicleType().name(), v.getMaxPayloadKg())).toList());
                }).filter(java.util.Objects::nonNull).limit(50).toList();
    }

    private Shipment lockAssigned(UUID shipmentId) {
        return shipments.findByIdForUpdate(shipmentId).filter(Shipment::isAssigned)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chuyến vận chuyển"));
    }

    private void notifyDriver(Shipment s, String title, String content) {
        if (s.getAssignedDriverId() == null) return;
        drivers.findById(s.getAssignedDriverId()).ifPresent(d ->
                notifications.notify(d.getUserId(), NotificationType.TRIP_STATUS_CHANGED, title, content, "SHIPMENT", s.getId()));
    }

    private static String clean(String value) { return value == null || value.isBlank() ? null : value.trim(); }
}
