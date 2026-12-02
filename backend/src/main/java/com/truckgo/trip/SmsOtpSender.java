package com.truckgo.trip;

import com.truckgo.messaging.MessageDispatcher;
import com.truckgo.messaging.OutboundMessage;
import com.truckgo.notification.NotificationRepository;
import com.truckgo.notification.NotificationService;
import com.truckgo.shipment.ShipmentRepository;
import com.truckgo.shipment.ShipmentStop;
import com.truckgo.shipment.StopType;
import com.truckgo.user.ContactNormalizer;
import com.truckgo.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * app.trip.otp-channel=sms: the code goes by SMS to the customer's phone and to the contact phone of every delivery
 * stop (the receiver is often not the customer), and stays in the customer's in-app inbox as before. SMS cannot be
 * recalled, so {@link #revoke} only redacts the in-app copy; the code itself still expires and is single-use.
 */
@Component
@ConditionalOnProperty(value = "app.trip.otp-channel", havingValue = "sms")
class SmsOtpSender implements OtpSender {
    private static final Logger log = LoggerFactory.getLogger(SmsOtpSender.class);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm dd/MM").withZone(ZoneId.of("Asia/Ho_Chi_Minh"));
    private final InAppOtpSender inApp;
    private final MessageDispatcher messages;
    private final UserRepository users;
    private final ShipmentRepository shipments;

    SmsOtpSender(NotificationService notifications, NotificationRepository repository, MessageDispatcher messages, UserRepository users, ShipmentRepository shipments) {
        this.inApp = new InAppOtpSender(notifications, repository);
        this.messages = messages;
        this.users = users;
        this.shipments = shipments;
    }

    @Override public String channel() { return "sms"; }

    @Override
    public void send(UUID customerUserId, UUID shipmentId, String shipmentCode, String code, Instant expiresAt) {
        inApp.send(customerUserId, shipmentId, shipmentCode, code, expiresAt);
        Set<String> phones = new LinkedHashSet<>();
        users.findById(customerUserId).map(u -> u.getPhone()).ifPresent(phones::add);
        shipments.findById(shipmentId).ifPresent(s -> {
            for (ShipmentStop stop : s.getStops()) {
                if (stop.getStopType() != StopType.DELIVERY || stop.getContactPhone() == null) continue;
                try { phones.add(ContactNormalizer.phone(stop.getContactPhone())); }
                catch (IllegalArgumentException ex) { log.info("Delivery contact phone of shipment {} is not a valid mobile number; SMS skipped", shipmentId); }
            }
        });
        phones.remove(null);
        String text = "TruckGo: Ma nhan hang don " + shipmentCode + " la " + code + ", hieu luc den " + TIME.format(expiresAt)
                + ". Chi dua ma cho tai xe khi da nhan du hang.";
        for (String phone : phones) messages.sendAfterCommit(OutboundMessage.sms(phone, text, true));
    }

    @Override public void revoke(UUID shipmentId) { inApp.revoke(shipmentId); }

    @Override
    public void sendForVehicle(UUID customerUserId, UUID shipmentId, UUID legId, String label, String code, Instant expiresAt) {
        inApp.sendForVehicle(customerUserId, shipmentId, legId, label, code, expiresAt);
        users.findById(customerUserId).map(u -> u.getPhone()).filter(p -> p != null).ifPresent(phone -> messages.sendAfterCommit(OutboundMessage.sms(phone,
                "TruckGo: Ma nhan hang " + ascii(label) + " la " + code + ", hieu luc den " + TIME.format(expiresAt) + ". Chi dua ma cho tai xe xe nay khi da nhan du hang.", true)));
    }

    @Override public void revokeVehicle(UUID legId) { inApp.revokeVehicle(legId); }

    private static String ascii(String s) {
        return java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").replace('đ', 'd').replace('Đ', 'D');
    }
}
