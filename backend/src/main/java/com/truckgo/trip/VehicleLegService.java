package com.truckgo.trip;

import com.truckgo.admin.AdminAuditService;
import com.truckgo.common.exception.BusinessRuleException;
import com.truckgo.common.exception.FieldErrorException;
import com.truckgo.common.exception.ResourceNotFoundException;
import com.truckgo.common.response.PageResponse;
import com.truckgo.driver.DriverProfile;
import com.truckgo.driver.DriverProfileRepository;
import com.truckgo.marketplace.AssignmentStatus;
import com.truckgo.marketplace.ShipmentAssignmentRepository;
import com.truckgo.notification.NotificationService;
import com.truckgo.notification.NotificationType;
import com.truckgo.shipment.AttachmentFileType;
import com.truckgo.shipment.Shipment;
import com.truckgo.shipment.ShipmentAttachment;
import com.truckgo.shipment.ShipmentAttachmentRepository;
import com.truckgo.shipment.ShipmentAttachmentService;
import com.truckgo.shipment.ShipmentRepository;
import com.truckgo.shipment.ShipmentStatus;
import com.truckgo.shipment.ShipmentStatusHistory;
import com.truckgo.shipment.ShipmentStatusHistoryRepository;
import com.truckgo.shipment.ShipmentStop;
import com.truckgo.shipment.StopType;
import com.truckgo.trip.dto.TripDtos.LocationAck;
import com.truckgo.trip.dto.TripDtos.LocationRequest;
import com.truckgo.trip.dto.TripDtos.MilestoneRequest;
import com.truckgo.trip.dto.TripDtos.PhotoView;
import com.truckgo.trip.dto.TripDtos.TrackingPoint;
import com.truckgo.trip.dto.TripDtos.TrackingPolicy;
import com.truckgo.trip.dto.TripDtos.TrackingView;
import com.truckgo.trip.dto.TripDtos.VehicleView;
import com.truckgo.user.User;
import com.truckgo.user.UserRepository;
import com.truckgo.vehicle.Vehicle;
import com.truckgo.vehicle.VehicleRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Separate trips for the extra vehicles of a multi-vehicle order (Sprint 9): each extra driver records their own
 * milestones, proof photos and GPS, and each vehicle gets its own delivery code that the receiver confirms. The order
 * completes only when the lead vehicle and every extra vehicle are confirmed (see {@link VehicleLegGate}).
 */
@Service
public class VehicleLegService {
    private static final Logger log = LoggerFactory.getLogger(VehicleLegService.class);
    /** Order states in which extra vehicles may work on their leg. */
    static final Set<ShipmentStatus> OPEN = EnumSet.of(ShipmentStatus.ASSIGNED, ShipmentStatus.DRIVER_ARRIVED, ShipmentStatus.PICKED_UP,
            ShipmentStatus.IN_TRANSIT, ShipmentStatus.DELIVERED, ShipmentStatus.DELIVERY_FAILED, ShipmentStatus.RETURNING);

    public record StopBrief(int sequenceNo, StopType type, String address, String contactName, String contactPhone, BigDecimal latitude, BigDecimal longitude) { }
    public record LegPosition(String state, BigDecimal latitude, BigDecimal longitude, BigDecimal accuracy, Instant recordedAt, Long ageSeconds) { }
    public record LegView(UUID id, int slotNo, VehicleLeg.Status status, String driverName, String driverPhone, VehicleView vehicle,
                          Instant arrivedAt, Instant pickedUpAt, Instant startedAt, Instant deliveredAt, Instant confirmedAt,
                          LegPosition position, boolean codePending, Instant codeExpiresAt, int attemptsLeft, boolean codeLocked,
                          Instant resendAvailableAt, List<PhotoView> photos, com.truckgo.trip.dto.TripDtos.EtaView eta) { }
    public record LeadView(String driverName, String driverPhone, VehicleView vehicle, ShipmentStatus status, boolean confirmed, TrackingView tracking) { }
    public record VehiclesView(UUID shipmentId, String shipmentCode, ShipmentStatus status, int vehicleCount, LeadView lead, List<LegView> legs, long waitingVehicles) { }
    public record DriverLegDetail(UUID shipmentId, String shipmentCode, ShipmentStatus orderStatus, Instant pickupTime, Instant deliveryDeadline,
                                  String customerName, String customerPhone, String leadDriverName, String leadDriverPhone, List<StopBrief> stops,
                                  LegView leg, String nextAction, boolean requireDeliveryPhoto, TrackingPolicy policy) { }
    public record DriverLegSummary(UUID shipmentId, String shipmentCode, VehicleLeg.Status status, ShipmentStatus orderStatus, Instant pickupTime,
                                   String pickupAddress, String deliveryAddress, String plateNumber) { }

    private final VehicleLegRepository legs;
    private final VehicleLegLocationRepository locations;
    private final VehicleLegGate gate;
    private final ShipmentRepository shipments;
    private final ShipmentAssignmentRepository assignments;
    private final DriverProfileRepository drivers;
    private final UserRepository users;
    private final VehicleRepository vehicles;
    private final ShipmentAttachmentRepository attachments;
    private final ShipmentAttachmentService storage;
    private final MilestoneAttachmentRepository milestoneAttachments;
    private final ShipmentStatusHistoryRepository statusHistory;
    private final DeliveryConfirmationService confirmations;
    private final TrackingService tracking;
    private final OtpCodec codec;
    private final OtpSender sender;
    private final NotificationService notifications;
    private final AdminAuditService audit;
    private final TrackingProperties trackingProperties;
    private final TripProperties tripProperties;
    private final Clock clock;
    private EtaEstimator eta;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setEta(EtaEstimator eta) { this.eta = eta; }

    public VehicleLegService(VehicleLegRepository legs, VehicleLegLocationRepository locations, VehicleLegGate gate, ShipmentRepository shipments,
                             ShipmentAssignmentRepository assignments, DriverProfileRepository drivers, UserRepository users, VehicleRepository vehicles,
                             ShipmentAttachmentRepository attachments, ShipmentAttachmentService storage, MilestoneAttachmentRepository milestoneAttachments,
                             ShipmentStatusHistoryRepository statusHistory, DeliveryConfirmationService confirmations, TrackingService tracking,
                             OtpCodec codec, OtpSender sender, NotificationService notifications, AdminAuditService audit,
                             TrackingProperties trackingProperties, TripProperties tripProperties, Clock clock) {
        this.legs = legs;
        this.locations = locations;
        this.gate = gate;
        this.shipments = shipments;
        this.assignments = assignments;
        this.drivers = drivers;
        this.users = users;
        this.vehicles = vehicles;
        this.attachments = attachments;
        this.storage = storage;
        this.milestoneAttachments = milestoneAttachments;
        this.statusHistory = statusHistory;
        this.confirmations = confirmations;
        this.tracking = tracking;
        this.codec = codec;
        this.sender = sender;
        this.notifications = notifications;
        this.audit = audit;
        this.trackingProperties = trackingProperties;
        this.tripProperties = tripProperties;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ driver

    @Transactional(readOnly = true)
    public PageResponse<DriverLegSummary> myLegs(UUID userId, boolean active, int page, int size) {
        DriverProfile driver = drivers.findByUserId(userId).orElseThrow(TripTransitionService::notFound);
        Set<VehicleLeg.Status> statuses = active ? EnumSet.of(VehicleLeg.Status.ASSIGNED, VehicleLeg.Status.ARRIVED, VehicleLeg.Status.PICKED_UP,
                VehicleLeg.Status.IN_TRANSIT, VehicleLeg.Status.DELIVERED) : EnumSet.allOf(VehicleLeg.Status.class);
        var rows = legs.findByDriverIdAndStatusIn(driver.getId(), statuses,
                PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 50), Sort.by(Sort.Direction.DESC, "createdAt")));
        return PageResponse.of(rows, l -> {
            Shipment s = shipments.findById(l.getShipmentId()).orElseThrow();
            List<ShipmentStop> stops = sortedStops(s);
            return new DriverLegSummary(s.getId(), s.getShipmentCode(), l.getStatus(), s.getStatus(), s.getPickupTime(),
                    stops.isEmpty() ? null : stops.getFirst().getFullAddress(), stops.isEmpty() ? null : stops.getLast().getFullAddress(),
                    vehicles.findById(l.getVehicleId()).map(Vehicle::getPlateNumber).orElse(null));
        });
    }

    /**
     * The extra driver's view of their leg. Legs are created on first access, so drivers assigned before this feature
     * see theirs too.
     */
    @Transactional
    public DriverLegDetail detail(UUID userId, UUID shipmentId) {
        DriverProfile driver = drivers.findByUserId(userId).orElseThrow(TripTransitionService::notFound);
        Shipment s = shipments.findById(shipmentId).orElseThrow(TripTransitionService::notFound);
        VehicleLeg leg = legOf(s, driver);
        return detail(s, leg);
    }

    @Transactional
    public DriverLegDetail arrive(UUID userId, UUID shipmentId, MilestoneRequest r) {
        return act(userId, shipmentId, (s, leg, driver, now) -> {
            leg.arrive(now);
            history(s, driver, "Xe " + leg.getSlotNo() + " đã đến điểm lấy hàng", r.note());
        });
    }

    @Transactional
    public DriverLegDetail pickUp(UUID userId, UUID shipmentId, MilestoneRequest r) {
        return act(userId, shipmentId, (s, leg, driver, now) -> {
            link(s, leg, r.attachmentIds(), AttachmentFileType.PICKUP_PHOTO, MilestoneAttachment.Milestone.PICKUP, userId);
            leg.pickUp(now);
            history(s, driver, "Xe " + leg.getSlotNo() + " đã nhận hàng", r.note());
            notifyCustomer(s, "Đơn " + s.getShipmentCode() + ": xe " + leg.getSlotNo() + " đã nhận hàng", "Xe số " + leg.getSlotNo() + " đã nhận hàng.");
        });
    }

    @Transactional
    public DriverLegDetail start(UUID userId, UUID shipmentId, MilestoneRequest r) {
        return act(userId, shipmentId, (s, leg, driver, now) -> {
            leg.start(now);
            history(s, driver, "Xe " + leg.getSlotNo() + " bắt đầu vận chuyển", r.note());
        });
    }

    /** IN_TRANSIT -> DELIVERED for this vehicle: frees its schedule and sends the receiver this vehicle's code. */
    @Transactional
    public DriverLegDetail deliver(UUID userId, UUID shipmentId, MilestoneRequest r) {
        return act(userId, shipmentId, (s, leg, driver, now) -> {
            if (tripProperties.requireDeliveryPhoto() && r.attachmentIds().isEmpty())
                throw TripErrors.unprocessable(TripErrors.PHOTO_REQUIRED, "Cần ít nhất một ảnh bằng chứng giao hàng");
            link(s, leg, r.attachmentIds(), AttachmentFileType.DELIVERY_PHOTO, MilestoneAttachment.Milestone.DELIVERY, userId);
            leg.deliver(now);
            assignments.findById(leg.getAssignmentId()).filter(a -> a.getStatus() == AssignmentStatus.ACTIVE).ifPresent(a -> a.finish(now));
            issueCode(s, leg, now);
            history(s, driver, "Xe " + leg.getSlotNo() + " xác nhận đã giao hàng", r.note());
        });
    }

    @Transactional
    public LocationAck location(UUID userId, UUID shipmentId, LocationRequest request) {
        DriverProfile driver = drivers.findByUserId(userId).orElseThrow(TripTransitionService::notFound);
        Shipment s = shipments.findById(shipmentId).orElseThrow(TripTransitionService::notFound);
        VehicleLeg leg = legs.findByIdForUpdate(legOf(s, driver).getId()).orElseThrow(TripTransitionService::notFound);
        if (leg.getStatus() != VehicleLeg.Status.IN_TRANSIT)
            throw BusinessRuleException.conflict(TripErrors.TRACKING_NOT_ACTIVE, "Chỉ chia sẻ vị trí khi xe đang vận chuyển");
        if (leg.isSharingPaused()) throw BusinessRuleException.conflict(TripErrors.TRACKING_NOT_ACTIVE, "Bạn đang tạm dừng chia sẻ vị trí");
        Instant now = clock.instant();
        Instant recordedAt = TrackingService.fixTime(request, now);
        if (recordedAt.isAfter(now.plus(trackingProperties.maxFutureSkew())))
            throw TripErrors.unprocessable(TripErrors.LOCATION_INVALID_TIME, "Giờ trên thiết bị nhanh hơn giờ hệ thống, hãy kiểm tra đồng hồ thiết bị");
        if (recordedAt.isBefore(now.minus(trackingProperties.maxAge())))
            throw TripErrors.unprocessable(TripErrors.LOCATION_TOO_OLD, "Thiết bị gửi vị trí đã cũ; hãy đợi thiết bị xác định vị trí mới");
        GeoFix fix = new GeoFix(request.latitude(), request.longitude());
        if (leg.getLastRecordedAt() != null) {
            if (recordedAt.equals(leg.getLastRecordedAt())) return ack(false, "DUPLICATE", recordedAt);
            if (recordedAt.isBefore(leg.getLastRecordedAt())) return ack(false, "OUT_OF_ORDER", recordedAt);
            double seconds = Math.max(Duration.between(leg.getLastRecordedAt(), recordedAt).toMillis() / 1000.0, 1);
            double kmh = fix.metersTo(new GeoFix(leg.getLastLatitude(), leg.getLastLongitude())) / seconds * 3.6;
            if (kmh > trackingProperties.maxSpeedKmh())
                throw TripErrors.unprocessable(TripErrors.LOCATION_IMPLAUSIBLE, "Vị trí thay đổi bất thường so với lần gửi trước");
            if (leg.getLastReceivedAt() != null && Duration.between(leg.getLastReceivedAt(), now).compareTo(trackingProperties.minInterval()) < 0)
                throw new BusinessRuleException(HttpStatus.TOO_MANY_REQUESTS, TripErrors.LOCATION_RATE_LIMITED, "Gửi vị trí quá dày, vui lòng giảm tần suất",
                        Map.of("retryAfterSeconds", Math.max(trackingProperties.minInterval().toSeconds(), 1)));
        }
        try {
            locations.saveAndFlush(new VehicleLegLocation(leg.getId(), fix.latitude(), fix.longitude(), request.accuracy(), request.speed(), request.heading(), recordedAt, now));
        } catch (DataIntegrityViolationException ex) {
            return ack(false, "DUPLICATE", recordedAt);
        }
        leg.recordFix(fix.latitude(), fix.longitude(), request.accuracy(), recordedAt, now);
        legs.flush();
        return ack(true, null, recordedAt);
    }

    @Transactional
    public DriverLegDetail pause(UUID userId, UUID shipmentId, boolean pause) {
        return act(userId, shipmentId, (s, leg, driver, now) -> {
            if (leg.getStatus() != VehicleLeg.Status.IN_TRANSIT) throw BusinessRuleException.conflict(TripErrors.TRACKING_NOT_ACTIVE, "Xe không ở trạng thái chia sẻ vị trí");
            leg.setSharingPaused(pause, now);
        });
    }

    /** Not transactional: the attachment pipeline checks under the order's lock but uploads without holding it. */
    public PhotoView uploadPhoto(UUID userId, UUID shipmentId, AttachmentFileType purpose, MultipartFile file) {
        if (purpose != AttachmentFileType.PICKUP_PHOTO && purpose != AttachmentFileType.DELIVERY_PHOTO && purpose != AttachmentFileType.INCIDENT_PHOTO)
            throw new IllegalArgumentException("purpose phải là PICKUP_PHOTO, DELIVERY_PHOTO hoặc INCIDENT_PHOTO");
        DriverProfile driver = drivers.findByUserId(userId).orElseThrow(TripTransitionService::notFound);
        ShipmentAttachment a = storage.store(shipmentId, file, purpose, userId, shipment -> {
            VehicleLeg leg = legs.findFirstByShipmentIdAndDriverIdOrderByCreatedAtDesc(shipmentId, driver.getId()).orElseThrow(TripTransitionService::notFound);
            boolean ok = switch (purpose) {
                case PICKUP_PHOTO -> leg.getStatus() == VehicleLeg.Status.ASSIGNED || leg.getStatus() == VehicleLeg.Status.ARRIVED;
                case DELIVERY_PHOTO -> leg.getStatus() == VehicleLeg.Status.IN_TRANSIT;
                default -> leg.getStatus() != VehicleLeg.Status.CONFIRMED;
            };
            if (!ok) throw BusinessRuleException.conflict(TripErrors.INVALID_TRIP_STATUS, "Không thể tải loại ảnh này khi xe ở trạng thái " + leg.getStatus());
            long cap = (long) tripProperties.maxTripPhotos() * Math.max(shipment.getVehicleCount(), 1);
            if (attachments.countByShipmentIdAndFileTypeIn(shipmentId, AttachmentFileType.TRIP_PHOTOS) >= cap)
                throw BusinessRuleException.conflict(TripErrors.INVALID_TRIP_STATUS, "Đơn đã đạt số ảnh tối đa");
        });
        return photo(a, "/api/v1/driver/legs/" + shipmentId + "/photos/");
    }

    @Transactional(readOnly = true)
    public ShipmentAttachmentService.Content openPhoto(UUID userId, UUID shipmentId, UUID attachmentId) {
        DriverProfile driver = drivers.findByUserId(userId).orElseThrow(TripTransitionService::notFound);
        legs.findFirstByShipmentIdAndDriverIdOrderByCreatedAtDesc(shipmentId, driver.getId()).orElseThrow(TripTransitionService::notFound);
        return storage.openAuthorised(shipmentId, attachmentId);
    }

    // ------------------------------------------------------------------ customer / admin

    @Transactional
    public VehiclesView customerVehicles(UUID customerId, UUID shipmentId) {
        Shipment s = shipments.findById(shipmentId).filter(x -> x.isOwnedBy(customerId) && x.isAssigned()).orElseThrow(TripTransitionService::notFound);
        return vehicles(s);
    }

    @Transactional
    public VehiclesView adminVehicles(UUID shipmentId) {
        return vehicles(shipments.findById(shipmentId).filter(Shipment::isAssigned).orElseThrow(TripTransitionService::notFound));
    }

    /** The receiver confirms one extra vehicle with its code; wrong guesses are kept even though the request fails. */
    @Transactional(noRollbackFor = BusinessRuleException.class)
    public VehiclesView confirm(UUID customerId, UUID shipmentId, UUID legId, String otp, String note) {
        Shipment s = shipments.findByIdForUpdate(shipmentId).filter(x -> x.isOwnedBy(customerId)).orElseThrow(TripTransitionService::notFound);
        VehicleLeg leg = legs.findByIdForUpdate(legId).filter(l -> l.getShipmentId().equals(shipmentId)).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy xe"));
        if (leg.getStatus() != VehicleLeg.Status.DELIVERED) throw TripErrors.status(VehicleLeg.Status.DELIVERED.name(), leg.getStatus());
        Instant now = clock.instant();
        if (leg.isCodeLocked()) throw BusinessRuleException.conflict(TripErrors.OTP_LOCKED, "Đã nhập sai quá số lần cho phép, vui lòng yêu cầu mã mới");
        if (leg.isCodeExpiredAt(now)) throw BusinessRuleException.conflict(TripErrors.OTP_EXPIRED, "Mã xác nhận đã hết hạn, vui lòng yêu cầu mã mới");
        if (otp == null || !codec.matches(leg.getId(), otp.trim(), leg.getOtpHash())) {
            boolean locked = leg.failCode(now);
            legs.flush();
            if (locked) throw BusinessRuleException.conflict(TripErrors.OTP_LOCKED, "Đã nhập sai quá số lần cho phép, vui lòng yêu cầu mã mới");
            throw new BusinessRuleException(HttpStatus.UNPROCESSABLE_ENTITY, TripErrors.OTP_INVALID, "Mã xác nhận không đúng", Map.of("attemptsLeft", leg.codeAttemptsLeft()));
        }
        String clean = TripTransitionService.clean(note);
        leg.confirm(now, customerId, clean);
        legs.flush();
        sender.revokeVehicle(leg.getId());
        afterConfirmed(s, leg, customerId, "Khách hàng xác nhận nhận hàng từ xe " + leg.getSlotNo() + (clean == null ? "" : ": " + clean));
        return vehicles(s);
    }

    @Transactional
    public VehiclesView resend(UUID customerId, UUID shipmentId, UUID legId) {
        Shipment s = shipments.findByIdForUpdate(shipmentId).filter(x -> x.isOwnedBy(customerId)).orElseThrow(TripTransitionService::notFound);
        VehicleLeg leg = legs.findByIdForUpdate(legId).filter(l -> l.getShipmentId().equals(shipmentId)).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy xe"));
        if (leg.getStatus() != VehicleLeg.Status.DELIVERED) throw TripErrors.status(VehicleLeg.Status.DELIVERED.name(), leg.getStatus());
        Instant now = clock.instant();
        Instant available = leg.getOtpLastSentAt() == null ? now : leg.getOtpLastSentAt().plus(tripProperties.otpResendCooldown());
        if (now.isBefore(available))
            throw new BusinessRuleException(HttpStatus.TOO_MANY_REQUESTS, TripErrors.OTP_RESEND_TOO_SOON, "Vui lòng chờ trước khi yêu cầu mã mới",
                    Map.of("retryAfterSeconds", Math.max(Duration.between(now, available).toSeconds(), 1)));
        if (leg.getOtpSendCount() >= tripProperties.otpMaxSends())
            throw BusinessRuleException.conflict(TripErrors.OTP_RESEND_LIMIT, "Đã gửi lại mã quá số lần cho phép, vui lòng liên hệ hỗ trợ");
        sender.revokeVehicle(leg.getId());
        issueCode(s, leg, now);
        return vehicles(s);
    }

    /** When the receiver cannot use the code (lost phone, receiver absent but goods signed for), an admin confirms with a reason. */
    @Transactional
    public VehiclesView forceConfirm(UUID adminId, UUID shipmentId, UUID legId, String reason) {
        String why = TripTransitionService.clean(reason);
        if (why == null) throw FieldErrorException.invalid("reason", "Cần nêu lý do");
        Shipment s = shipments.findByIdForUpdate(shipmentId).orElseThrow(TripTransitionService::notFound);
        VehicleLeg leg = legs.findByIdForUpdate(legId).filter(l -> l.getShipmentId().equals(shipmentId)).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy xe"));
        Instant now = clock.instant();
        leg.forceConfirm(now, adminId, why);
        legs.flush();
        assignments.findById(leg.getAssignmentId()).filter(a -> a.getStatus() == AssignmentStatus.ACTIVE).ifPresent(a -> a.finish(now));
        sender.revokeVehicle(leg.getId());
        audit.record(adminId, "VEHICLE_LEG_FORCE_CONFIRMED", "SHIPMENT", shipmentId, s.getShipmentCode() + " xe " + leg.getSlotNo() + ": " + why);
        afterConfirmed(s, leg, adminId, "Quản trị viên xác nhận thay xe " + leg.getSlotNo() + ": " + why);
        return vehicles(s);
    }

    @Transactional(readOnly = true)
    public PageResponse<TrackingPoint> history(UUID shipmentId, UUID legId, int page, int size) {
        legs.findById(legId).filter(l -> l.getShipmentId().equals(shipmentId)).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy xe"));
        return PageResponse.of(locations.findByLegIdOrderByRecordedAtAsc(legId, PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 500))),
                l -> new TrackingPoint(l.getLatitude(), l.getLongitude(), l.getAccuracy(), l.getSpeed(), l.getHeading(), l.getRecordedAt()));
    }

    public Shipment requireCustomerShipment(UUID customerId, UUID shipmentId) {
        return shipments.findById(shipmentId).filter(x -> x.isOwnedBy(customerId)).orElseThrow(TripTransitionService::notFound);
    }

    /** Retention: extra vehicles' GPS fixes follow app.tracking.retention like the lead's. */
    @org.springframework.scheduling.annotation.Scheduled(cron = "${app.tracking.retention-cron:0 30 3 * * *}")
    @Transactional
    public void purgeOld() {
        int deleted = locations.deleteReceivedBefore(clock.instant().minus(trackingProperties.retention()));
        if (deleted > 0) log.info("Vehicle leg tracking retention deleted {} fixes", deleted);
    }

    // ------------------------------------------------------------------ internals

    @FunctionalInterface
    private interface Step { void apply(Shipment s, VehicleLeg leg, DriverProfile driver, Instant now); }

    private DriverLegDetail act(UUID userId, UUID shipmentId, Step step) {
        DriverProfile driver = drivers.findByUserId(userId).orElseThrow(TripTransitionService::notFound);
        Shipment s = shipments.findByIdForUpdate(shipmentId).orElseThrow(TripTransitionService::notFound);
        VehicleLeg leg = legs.findByIdForUpdate(legOf(s, driver).getId()).orElseThrow(TripTransitionService::notFound);
        if (!OPEN.contains(s.getStatus()))
            throw BusinessRuleException.conflict(TripErrors.INVALID_TRIP_STATUS, "Đơn đang ở trạng thái " + s.getStatus() + ", không thể cập nhật chuyến của xe");
        step.apply(s, leg, driver, clock.instant());
        legs.flush();
        log.info("Vehicle leg shipment={} slot={} status={}", shipmentId, leg.getSlotNo(), leg.getStatus());
        return detail(s, leg);
    }

    /** The calling driver's leg of the order; drivers who are not an extra vehicle of it get 404. */
    private VehicleLeg legOf(Shipment s, DriverProfile driver) {
        if (s.isAssignedTo(driver.getId()) || !s.isAssigned()) throw TripTransitionService.notFound();
        return gate.ensure(s).stream().filter(l -> l.getDriverId().equals(driver.getId())).findFirst().orElseThrow(TripTransitionService::notFound);
    }

    private void issueCode(Shipment s, VehicleLeg leg, Instant now) {
        String code = codec.newCode();
        leg.issueCode(codec.hash(leg.getId(), code), now.plus(tripProperties.otpTtl()), tripProperties.otpMaxAttempts(), now);
        legs.flush();
        String plate = vehicles.findById(leg.getVehicleId()).map(Vehicle::getPlateNumber).orElse("");
        sender.sendForVehicle(s.getCustomerId(), s.getId(), leg.getId(), "đơn " + s.getShipmentCode() + " – xe " + leg.getSlotNo() + (plate.isEmpty() ? "" : " (" + plate + ")"),
                code, leg.getOtpExpiresAt());
    }

    private void afterConfirmed(Shipment s, VehicleLeg leg, UUID actorId, String reason) {
        statusHistory.save(new ShipmentStatusHistory(s.getId(), s.getStatus(), s.getStatus(), actorId, reason));
        drivers.findById(leg.getDriverId()).ifPresent(d -> notifications.notify(d.getUserId(), NotificationType.DELIVERY_CONFIRMED,
                "Đơn " + s.getShipmentCode() + ": đã xác nhận xe của bạn", "Khách hàng đã xác nhận nhận hàng từ xe của bạn.", "SHIPMENT", s.getId()));
        if (s.getStatus() == ShipmentStatus.DELIVERED && confirmations.leadConfirmed(s.getId()) && gate.pending(s) == 0)
            confirmations.complete(s, actorId, "Tất cả các xe đã được xác nhận giao hàng");
    }

    private VehiclesView vehicles(Shipment s) {
        List<VehicleLeg> rows = gate.ensure(s);
        User leadUser = s.getAssignedDriverId() == null ? null : drivers.findById(s.getAssignedDriverId()).flatMap(d -> users.findById(d.getUserId())).orElse(null);
        boolean leadConfirmed = s.getStatus() == ShipmentStatus.COMPLETED || confirmations.leadConfirmed(s.getId());
        LeadView lead = new LeadView(leadUser == null ? null : leadUser.getFullName(), leadUser == null ? null : leadUser.getPhone(),
                TripQueryService.vehicle(s.getAssignedVehicleId() == null ? null : vehicles.findById(s.getAssignedVehicleId()).orElse(null)),
                s.getStatus(), leadConfirmed, tracking.current(s));
        List<LegView> views = rows.stream().map(l -> view(s, l, "/api/v1/shipments/" + s.getId() + "/attachments/")).toList();
        long waiting = rows.stream().filter(l -> !l.isDone()).count();
        return new VehiclesView(s.getId(), s.getShipmentCode(), s.getStatus(), s.getVehicleCount(), lead, views, waiting);
    }

    private DriverLegDetail detail(Shipment s, VehicleLeg leg) {
        User customer = users.findById(s.getCustomerId()).orElse(null);
        User leadUser = s.getAssignedDriverId() == null ? null : drivers.findById(s.getAssignedDriverId()).flatMap(d -> users.findById(d.getUserId())).orElse(null);
        List<StopBrief> stops = sortedStops(s).stream().map(st -> new StopBrief(st.getSequenceNo(), st.getStopType(), st.getFullAddress(), st.getContactName(),
                st.getContactPhone(), st.getLatitude(), st.getLongitude())).toList();
        String next = switch (leg.getStatus()) {
            case ASSIGNED -> "ARRIVE";
            case ARRIVED -> "PICKUP";
            case PICKED_UP -> "START";
            case IN_TRANSIT -> "DELIVER";
            case DELIVERED -> "AWAIT_CONFIRMATION";
            case CONFIRMED -> "DONE";
        };
        return new DriverLegDetail(s.getId(), s.getShipmentCode(), s.getStatus(), s.getPickupTime(), s.getDeliveryDeadline(),
                customer == null ? null : customer.getFullName(), customer == null ? null : customer.getPhone(),
                leadUser == null ? null : leadUser.getFullName(), leadUser == null ? null : leadUser.getPhone(), stops,
                view(s, leg, "/api/v1/driver/legs/" + s.getId() + "/photos/"), next, tripProperties.requireDeliveryPhoto(), tracking.policy());
    }

    private LegView view(Shipment s, VehicleLeg l, String photoPrefix) {
        Instant now = clock.instant();
        User u = drivers.findById(l.getDriverId()).flatMap(d -> users.findById(d.getUserId())).orElse(null);
        List<UUID> photoIds = milestoneAttachments.findByLegId(l.getId()).stream().map(MilestoneAttachment::getAttachmentId).toList();
        List<PhotoView> photos = attachments.findAllById(photoIds).stream().sorted(Comparator.comparing(ShipmentAttachment::getCreatedAt))
                .map(a -> photo(a, photoPrefix)).toList();
        boolean pending = l.getStatus() == VehicleLeg.Status.DELIVERED && l.getOtpHash() != null && !l.isCodeExpiredAt(now) && !l.isCodeLocked();
        Instant resendAt = l.getStatus() != VehicleLeg.Status.DELIVERED || l.getOtpSendCount() >= tripProperties.otpMaxSends() || l.getOtpLastSentAt() == null
                ? null : l.getOtpLastSentAt().plus(tripProperties.otpResendCooldown());
        LegPosition position = position(l, now);
        com.truckgo.trip.dto.TripDtos.EtaView arrival = null;
        if (eta != null && ("LIVE".equals(position.state()) || "STALE".equals(position.state()))) {
            ShipmentStop target = sortedStops(s).getLast();
            arrival = eta.estimate("leg:" + l.getId() + ":" + target.getId(), position.latitude(), position.longitude(), position.recordedAt(), target.getLatitude(), target.getLongitude());
        }
        return new LegView(l.getId(), l.getSlotNo(), l.getStatus(), u == null ? null : u.getFullName(), u == null ? null : u.getPhone(),
                TripQueryService.vehicle(vehicles.findById(l.getVehicleId()).orElse(null)), l.getArrivedAt(), l.getPickedUpAt(), l.getStartedAt(),
                l.getDeliveredAt(), l.getConfirmedAt(), position, pending, l.getOtpExpiresAt(), l.codeAttemptsLeft(),
                l.getStatus() == VehicleLeg.Status.DELIVERED && l.isCodeLocked(), resendAt, photos, arrival);
    }

    /** Same LIVE/STALE/OFFLINE rule as the lead's tracking; coordinates only while this vehicle is in transit. */
    LegPosition position(VehicleLeg l, Instant now) {
        if (l.getStatus() != VehicleLeg.Status.IN_TRANSIT) return new LegPosition(l.getStartedAt() == null ? "NOT_STARTED" : "ENDED", null, null, null, null, null);
        if (l.getLastRecordedAt() == null) return new LegPosition(l.isSharingPaused() ? "PAUSED" : "OFFLINE", null, null, null, null, null);
        long age = Math.max(Duration.between(l.getLastRecordedAt(), now).toSeconds(), 0);
        String state = l.isSharingPaused() ? "PAUSED" : age <= trackingProperties.liveThreshold().toSeconds() ? "LIVE"
                : age <= trackingProperties.staleThreshold().toSeconds() ? "STALE" : "OFFLINE";
        return new LegPosition(state, l.getLastLatitude(), l.getLastLongitude(), l.getLastAccuracy(), l.getLastRecordedAt(), age);
    }

    /** Proof photos must be this driver's own uploads of the right kind for this order, used only once. */
    private void link(Shipment s, VehicleLeg leg, List<UUID> ids, AttachmentFileType type, MilestoneAttachment.Milestone milestone, UUID userId) {
        for (UUID id : new HashSet<>(ids)) {
            ShipmentAttachment a = attachments.findByIdAndShipmentId(id, s.getId())
                    .filter(x -> x.getFileType() == type && x.getUploadedBy().equals(userId))
                    .orElseThrow(() -> FieldErrorException.invalid("attachments", "Ảnh không hợp lệ cho bước này"));
            if (milestoneAttachments.existsByAttachmentId(a.getId())) throw FieldErrorException.invalid("attachments", "Ảnh đã được dùng");
            milestoneAttachments.save(new MilestoneAttachment(s.getId(), milestone, a.getId(), leg.getId()));
        }
    }

    private void history(Shipment s, DriverProfile driver, String reason, String note) {
        String clean = TripTransitionService.clean(note);
        statusHistory.save(new ShipmentStatusHistory(s.getId(), s.getStatus(), s.getStatus(), driver.getUserId(), clean == null ? reason : reason + ": " + clean));
    }

    private void notifyCustomer(Shipment s, String title, String content) {
        notifications.notify(s.getCustomerId(), NotificationType.TRIP_STATUS_CHANGED, title, content, "SHIPMENT", s.getId());
    }

    private static List<ShipmentStop> sortedStops(Shipment s) {
        return s.getStops().stream().sorted(Comparator.comparingInt(ShipmentStop::getSequenceNo)).toList();
    }

    private static PhotoView photo(ShipmentAttachment a, String prefix) {
        return new PhotoView(a.getId(), a.getFileType(), a.getFileName(), a.getFileSize(), a.getCreatedAt(), prefix + a.getId() + "/content");
    }

    private LocationAck ack(boolean accepted, String reason, Instant recordedAt) { return new LocationAck(accepted, reason, recordedAt, tracking.policy()); }
}
