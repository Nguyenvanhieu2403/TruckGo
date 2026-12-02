package com.truckgo.chat;

import com.truckgo.common.exception.BusinessRuleException;
import com.truckgo.common.exception.ResourceNotFoundException;
import com.truckgo.common.exception.TooManyRequestsException;
import com.truckgo.driver.DriverProfile;
import com.truckgo.driver.DriverProfileRepository;
import com.truckgo.marketplace.AssignmentStatus;
import com.truckgo.marketplace.ShipmentAssignment;
import com.truckgo.marketplace.ShipmentAssignmentRepository;
import com.truckgo.notification.NotificationService;
import com.truckgo.notification.NotificationType;
import com.truckgo.shipment.Shipment;
import com.truckgo.shipment.ShipmentRepository;
import com.truckgo.shipment.ShipmentStatus;
import com.truckgo.user.User;
import com.truckgo.user.UserRepository;
import com.truckgo.user.UserRole;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Chat between the customer and the drivers of one order. Participants: the owner and every driver whose assignment is
 * ACTIVE or FINISHED (a removed driver loses access). Admins can read. Writable from the first assignment until
 * {@code app.chat.open-after-completion} after completion; never for cancelled or expired orders.
 */
@Service
public class ChatService {
    public static final String CLOSED_NOT_STARTED = "NOT_STARTED";
    public static final String CLOSED_ENDED = "ENDED";
    static final int PAGE = 200;
    private static final Set<ShipmentStatus> NEVER = EnumSet.of(ShipmentStatus.DRAFT, ShipmentStatus.CANCELLED, ShipmentStatus.EXPIRED);

    /** imageUrl: relative API path of an attached image (null for text-only messages). */
    public record MessageView(UUID id, String senderRole, String senderName, boolean mine, String body, Instant createdAt, String imageUrl) { }

    public record ChatView(UUID shipmentId, String shipmentCode, boolean writable, String closedReason, long unread, List<MessageView> messages) { }

    private final ShipmentMessageRepository messages;
    private final ShipmentRepository shipments;
    private final ShipmentAssignmentRepository assignments;
    private final DriverProfileRepository drivers;
    private final UserRepository users;
    private final NotificationService notifications;
    private final JdbcTemplate jdbc;
    private final ChatProperties properties;
    private final Clock clock;

    private com.truckgo.notification.NotificationStreamHub streamHub;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setStreamHub(com.truckgo.notification.NotificationStreamHub streamHub) { this.streamHub = streamHub; }

    public ChatService(ShipmentMessageRepository messages, ShipmentRepository shipments, ShipmentAssignmentRepository assignments, DriverProfileRepository drivers,
                       UserRepository users, NotificationService notifications, JdbcTemplate jdbc, ChatProperties properties, Clock clock) {
        this.messages = messages;
        this.shipments = shipments;
        this.assignments = assignments;
        this.drivers = drivers;
        this.users = users;
        this.notifications = notifications;
        this.jdbc = jdbc;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public ChatView view(UUID userId, UserRole role, UUID shipmentId) {
        Shipment shipment = require(userId, role, shipmentId);
        List<ShipmentMessage> latest = new ArrayList<>(messages.latest(shipmentId, PageRequest.of(0, PAGE)));
        Collections.reverse(latest);
        Map<UUID, User> senders = users.findAllById(latest.stream().map(ShipmentMessage::getSenderUserId).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        List<MessageView> list = latest.stream().map(m -> new MessageView(m.getId(), m.getSenderRole(),
                senders.containsKey(m.getSenderUserId()) ? senders.get(m.getSenderUserId()).getFullName() : null,
                m.getSenderUserId().equals(userId), m.getBody(), m.getCreatedAt(), imageUrl(role, shipmentId, m.getAttachmentId()))).toList();
        String closed = closedReason(shipment);
        long unread = role == UserRole.ADMIN ? 0 : messages.countFromOthersSince(shipmentId, userId, lastRead(shipmentId, userId));
        return new ChatView(shipmentId, shipment.getShipmentCode(), role != UserRole.ADMIN && closed == null, closed, unread, list);
    }

    @Transactional
    public MessageView send(UUID userId, UserRole role, UUID shipmentId, String text) { return send(userId, role, shipmentId, text, null); }

    /** Checks done before an image is uploaded (and again when the message is saved). */
    public void requireWritable(UUID userId, UserRole role, UUID shipmentId) {
        if (role == UserRole.ADMIN) throw new ResourceNotFoundException("Không tìm thấy cuộc trò chuyện");
        Shipment shipment = require(userId, role, shipmentId);
        String closed = closedReason(shipment);
        if (closed != null) throw BusinessRuleException.conflict("CHAT_CLOSED", CLOSED_NOT_STARTED.equals(closed)
                ? "Chỉ nhắn tin được khi đơn đã có tài xế" : "Cuộc trò chuyện của đơn này đã đóng");
    }

    @Transactional
    public MessageView send(UUID userId, UserRole role, UUID shipmentId, String text, UUID attachmentId) {
        requireWritable(userId, role, shipmentId);
        Shipment shipment = shipments.findById(shipmentId).orElseThrow(ChatService::notFound);
        String body = text == null ? "" : text.strip();
        if ((body.isEmpty() && attachmentId == null) || body.length() > 1000)
            throw new BusinessRuleException(org.springframework.http.HttpStatus.BAD_REQUEST, "INVALID_MESSAGE", "Tin nhắn dài 1–1000 ký tự");
        Instant now = clock.instant();
        if (messages.countBySenderUserIdAndCreatedAtAfter(userId, now.minusSeconds(60)) >= properties.maxMessagesPerMinute())
            throw new TooManyRequestsException("Bạn gửi tin nhắn quá nhanh, vui lòng thử lại sau ít phút", 60);

        Set<UUID> recipients = participants(shipment);
        recipients.remove(userId);
        // Only the first unread message of a burst raises a notification, so a conversation does not flood the bell.
        Set<UUID> notify = recipients.stream().filter(r -> messages.countFromOthersSince(shipmentId, r, lastRead(shipmentId, r)) == 0)
                .collect(Collectors.toSet());
        ShipmentMessage message = messages.saveAndFlush(new ShipmentMessage(shipmentId, userId, role.name(), body, now, attachmentId));
        markRead(shipmentId, userId, now);
        String sender = users.findById(userId).map(User::getFullName).orElse(role == UserRole.CUSTOMER ? "Khách hàng" : "Tài xế");
        String preview = body.isEmpty() ? "[Ảnh]" : body.length() > 120 ? body.substring(0, 120) + "…" : body;
        for (UUID recipient : notify)
            notifications.notify(recipient, NotificationType.CHAT_MESSAGE, "Tin nhắn mới đơn " + shipment.getShipmentCode(), sender + ": " + preview,
                    "SHIPMENT", shipmentId, "CHAT_MESSAGE:" + message.getId());
        // Realtime refresh for open chat panels (every participant, including the sender's other devices).
        if (streamHub != null) {
            Set<UUID> everyone = new LinkedHashSet<>(recipients);
            everyone.add(userId);
            streamHub.publishSignalAfterCommit(everyone, "chat", Map.of("shipmentId", shipmentId.toString(), "messageId", message.getId().toString()));
        }
        return new MessageView(message.getId(), message.getSenderRole(), sender, true, message.getBody(), message.getCreatedAt(), imageUrl(role, shipmentId, attachmentId));
    }

    private static String imageUrl(UserRole role, UUID shipmentId, UUID attachmentId) {
        if (attachmentId == null) return null;
        String base = switch (role) {
            case CUSTOMER -> "/api/v1/customer/shipments/";
            case DRIVER -> "/api/v1/driver/trips/";
            case ADMIN -> "/api/v1/admin/shipments/";
        };
        return base + shipmentId + "/chat/images/" + attachmentId;
    }

    /** An image of this order's chat, for a participant (or an admin). */
    @Transactional(readOnly = true)
    public UUID requireChatImage(UUID userId, UserRole role, UUID shipmentId, UUID attachmentId) {
        require(userId, role, shipmentId);
        if (!messages.existsByShipmentIdAndAttachmentId(shipmentId, attachmentId)) throw notFound();
        return attachmentId;
    }

    @Transactional
    public void read(UUID userId, UserRole role, UUID shipmentId) {
        if (role == UserRole.ADMIN) return;
        require(userId, role, shipmentId);
        markRead(shipmentId, userId, clock.instant());
    }

    // ------------------------------------------------------------------ rules

    private Shipment require(UUID userId, UserRole role, UUID shipmentId) {
        Shipment shipment = shipments.findById(shipmentId).orElseThrow(ChatService::notFound);
        boolean allowed = switch (role) {
            case ADMIN -> true;
            case CUSTOMER -> shipment.isOwnedBy(userId);
            case DRIVER -> participants(shipment).contains(userId);
        };
        if (!allowed) throw notFound();
        return shipment;
    }

    /** User ids of the owner and of every driver still or formerly carrying the order. */
    Set<UUID> participants(Shipment shipment) {
        Set<UUID> driverIds = new LinkedHashSet<>();
        List<ShipmentAssignment> all = assignments.findByShipmentIdOrderByAssignedAtAsc(shipment.getId());
        // Orders assigned before assignment rows existed only know their lead driver.
        if (all.isEmpty() && shipment.getAssignedDriverId() != null) driverIds.add(shipment.getAssignedDriverId());
        for (ShipmentAssignment a : all)
            if (a.getStatus() == AssignmentStatus.ACTIVE || a.getStatus() == AssignmentStatus.FINISHED) driverIds.add(a.getDriverId());
        Set<UUID> ids = new LinkedHashSet<>();
        ids.add(shipment.getCustomerId());
        drivers.findAllById(driverIds).stream().map(DriverProfile::getUserId).forEach(ids::add);
        return ids;
    }

    String closedReason(Shipment shipment) {
        if (NEVER.contains(shipment.getStatus())) return CLOSED_ENDED;
        if (shipment.getStatus() == ShipmentStatus.COMPLETED || shipment.getStatus() == ShipmentStatus.RETURNED) {
            Instant done = shipment.getStatus() == ShipmentStatus.RETURNED ? shipment.getReturnedAt() : shipment.getCompletedAt();
            return done != null && clock.instant().isAfter(done.plus(properties.openAfterCompletion())) ? CLOSED_ENDED : null;
        }
        boolean hasDriver = shipment.getAssignedDriverId() != null
                || assignments.findByShipmentIdAndStatusOrderBySlotNoAsc(shipment.getId(), AssignmentStatus.ACTIVE).size() > 0;
        return hasDriver ? null : CLOSED_NOT_STARTED;
    }

    private Instant lastRead(UUID shipmentId, UUID userId) {
        List<Timestamp> at = jdbc.queryForList("SELECT last_read_at FROM shipment_chat_reads WHERE shipment_id = ? AND user_id = ?", Timestamp.class, shipmentId, userId);
        return at.isEmpty() ? Instant.EPOCH : at.get(0).toInstant();
    }

    private void markRead(UUID shipmentId, UUID userId, Instant at) {
        jdbc.update("""
                INSERT INTO shipment_chat_reads (shipment_id, user_id, last_read_at) VALUES (?, ?, ?)
                ON CONFLICT (shipment_id, user_id) DO UPDATE SET last_read_at = GREATEST(shipment_chat_reads.last_read_at, EXCLUDED.last_read_at)""",
                shipmentId, userId, Timestamp.from(at));
    }

    private static ResourceNotFoundException notFound() { return new ResourceNotFoundException("Không tìm thấy cuộc trò chuyện"); }
}
