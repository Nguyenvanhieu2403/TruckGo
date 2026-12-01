package com.truckgo.account;

import com.truckgo.auth.RefreshTokenService;
import com.truckgo.auth.SessionRevokeReason;
import com.truckgo.common.exception.BusinessRuleException;
import com.truckgo.common.ratelimit.RateLimiter;
import com.truckgo.messaging.MessageDispatcher;
import com.truckgo.messaging.OutboundMessage;
import com.truckgo.user.ContactNormalizer;
import com.truckgo.user.User;
import com.truckgo.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

/**
 * E-mail/phone verification and password reset with six-digit codes.
 * <ul>
 *   <li>Requests always answer the same way whether or not the account exists, so they cannot be used to find out
 *   which e-mails/phones are registered. Throttling (cooldown per identifier, per-IP limit, codes per hour per
 *   account) applies equally to unknown identifiers.</li>
 *   <li>A code is bound to the contact it was sent to: if the account's e-mail/phone changed since, it no longer
 *   verifies anything. A new code supersedes the previous one.</li>
 *   <li>Wrong attempts are counted (and committed even though the request fails); after the limit the code is dead.</li>
 *   <li>Messages are sent after commit by {@link MessageDispatcher}; codes are never returned by the API or logged
 *   outside the development {@code log} provider.</li>
 * </ul>
 */
@Service
public class VerificationService {
    private static final Logger log = LoggerFactory.getLogger(VerificationService.class);
    static final String INVALID_CODE = "Mã xác nhận không đúng hoặc đã hết hạn";
    private static final String TOO_MANY = "Bạn đã yêu cầu quá nhiều lần. Vui lòng thử lại sau.";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.of("Asia/Ho_Chi_Minh"));

    private final UserRepository users;
    private final VerificationCodeRepository codes;
    private final CodeHasher hasher;
    private final MessageDispatcher messages;
    private final RateLimiter limiter;
    private final AccountProperties config;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenService refreshTokens;
    private final Clock clock;

    public VerificationService(UserRepository users, VerificationCodeRepository codes, CodeHasher hasher, MessageDispatcher messages,
                               RateLimiter limiter, AccountProperties config, PasswordEncoder passwordEncoder,
                               RefreshTokenService refreshTokens, Clock clock) {
        this.users = users;
        this.codes = codes;
        this.hasher = hasher;
        this.messages = messages;
        this.limiter = limiter;
        this.config = config;
        this.passwordEncoder = passwordEncoder;
        this.refreshTokens = refreshTokens;
        this.clock = clock;
    }

    /** A normalised e-mail or E.164 phone and the channel that reaches it. */
    public record Contact(String value, OutboundMessage.Channel channel) {
        VerificationPurpose verifyPurpose() { return channel == OutboundMessage.Channel.EMAIL ? VerificationPurpose.VERIFY_EMAIL : VerificationPurpose.VERIFY_PHONE; }
    }

    public static Optional<Contact> parse(String identifier) {
        if (identifier == null || identifier.isBlank()) return Optional.empty();
        try {
            if (ContactNormalizer.looksLikeEmail(identifier)) return Optional.of(new Contact(ContactNormalizer.email(identifier), OutboundMessage.Channel.EMAIL));
            return Optional.ofNullable(ContactNormalizer.phone(identifier)).map(phone -> new Contact(phone, OutboundMessage.Channel.SMS));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    public record ChannelStatus(boolean requireVerification, boolean emailAvailable, boolean smsAvailable) { }

    public ChannelStatus channels() {
        return new ChannelStatus(config.requireVerification(), messages.available(OutboundMessage.Channel.EMAIL), messages.available(OutboundMessage.Channel.SMS));
    }

    // ---------------------------------------------------------------- requests

    /** Sends a verification code to the given contact if it belongs to an account and is not verified yet. */
    @Transactional
    public void requestVerification(String identifier, String clientIp) {
        Contact contact = throttleRequest(identifier, clientIp, "verify");
        findUser(contact).filter(user -> !isVerified(user, contact)).ifPresent(user -> issue(user, contact, contact.verifyPurpose()));
    }

    /** Sends a password-reset code if the contact belongs to an account. */
    @Transactional
    public void requestPasswordReset(String identifier, String clientIp) {
        Contact contact = throttleRequest(identifier, clientIp, "reset");
        findUser(contact).ifPresent(user -> issue(user, contact, VerificationPurpose.RESET_PASSWORD));
    }

    /** Called right after registration when verification is required. Prefers e-mail, falls back to SMS. */
    @Transactional
    public void sendInitialVerification(User user) {
        Optional<Contact> contact = initialContact(user);
        if (contact.isEmpty()) {
            log.warn("No available channel to verify userId={}", user.getId());
            return;
        }
        issue(user, contact.get(), contact.get().verifyPurpose());
    }

    /** Tells the owner of an already-registered contact that someone tried to sign up with it (no code inside). */
    public void notifyDuplicateRegistration(Contact contact) {
        String text = "Có người vừa thử đăng ký TruckGo bằng " + (contact.channel() == OutboundMessage.Channel.EMAIL ? "email" : "số điện thoại")
                + " này, nhưng nó đã có tài khoản. Nếu là bạn, hãy đăng nhập hoặc dùng chức năng Quên mật khẩu. Nếu không, bạn có thể bỏ qua tin này.";
        messages.sendAfterCommit(contact.channel() == OutboundMessage.Channel.EMAIL
                ? OutboundMessage.email(contact.value(), "Tài khoản TruckGo của bạn đã tồn tại", text, false)
                : OutboundMessage.sms(contact.value(), "TruckGo: " + text, false));
    }

    // ---------------------------------------------------------------- confirmations

    /** Marks the contact verified. Throws 400 INVALID_CODE for any problem, without saying which. */
    @Transactional(noRollbackFor = BusinessRuleException.class)
    public User confirmVerification(String identifier, String code, String clientIp) {
        throttleConfirm(clientIp);
        Contact contact = parse(identifier).orElseThrow(VerificationService::invalidCode);
        User user = findUser(contact).orElseThrow(VerificationService::invalidCode);
        consume(user, contact, contact.verifyPurpose(), code);
        boolean marked = contact.channel() == OutboundMessage.Channel.EMAIL ? user.markEmailVerified(contact.value()) : user.markPhoneVerified(contact.value());
        if (!marked) throw invalidCode();
        log.info("Contact verified userId={} channel={}", user.getId(), contact.channel());
        return user;
    }

    /**
     * Sets a new password with a reset code, signs the account out everywhere and marks the contact verified (the code
     * proves control of it).
     */
    @Transactional(noRollbackFor = BusinessRuleException.class)
    public void resetPassword(String identifier, String code, String newPassword, String clientIp) {
        throttleConfirm(clientIp);
        Contact contact = parse(identifier).orElseThrow(VerificationService::invalidCode);
        User user = findUser(contact).orElseThrow(VerificationService::invalidCode);
        consume(user, contact, VerificationPurpose.RESET_PASSWORD, code);
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        if (contact.channel() == OutboundMessage.Channel.EMAIL) user.markEmailVerified(contact.value());
        else user.markPhoneVerified(contact.value());
        int revoked = refreshTokens.revokeAllForUser(user.getId(), SessionRevokeReason.PASSWORD_RESET);
        log.info("Password reset userId={} revokedSessions={}", user.getId(), revoked);
        String text = "Mật khẩu tài khoản TruckGo của bạn vừa được đặt lại và mọi thiết bị đã được đăng xuất. Nếu không phải bạn, hãy liên hệ hỗ trợ ngay.";
        messages.sendAfterCommit(contact.channel() == OutboundMessage.Channel.EMAIL
                ? OutboundMessage.email(contact.value(), "Mật khẩu TruckGo đã được đặt lại", text, false)
                : OutboundMessage.sms(contact.value(), "TruckGo: " + text, false));
    }

    @Transactional
    public int deleteExpired(Duration retention) { return codes.deleteExpiredBefore(clock.instant().minus(retention)); }

    // ---------------------------------------------------------------- internals

    private void issue(User user, Contact contact, VerificationPurpose purpose) {
        if (!messages.available(contact.channel())) {
            log.warn("{} channel unavailable; no {} code sent to userId={}", contact.channel(), purpose, user.getId());
            return;
        }
        Instant now = clock.instant();
        long recent = codes.countByUserIdAndPurposeAndCreatedAtAfter(user.getId(), purpose, now.minus(Duration.ofHours(1)));
        if (recent >= config.maxCodesPerHour()) {
            log.info("Code limit reached userId={} purpose={}", user.getId(), purpose);
            return;
        }
        codes.supersedeOpen(user.getId(), purpose, now);
        VerificationCode row = new VerificationCode(UUID.randomUUID(), user.getId(), purpose, contact.channel(), contact.value(),
                now.plus(config.codeTtl()), config.codeMaxAttempts(), now);
        String code = hasher.newCode();
        row.setCodeHash(hasher.hash(row.getId(), code));
        codes.save(row);
        messages.sendAfterCommit(message(contact, purpose, code, row.getExpiresAt()));
        log.info("Code issued userId={} purpose={} channel={}", user.getId(), purpose, contact.channel());
    }

    private void consume(User user, Contact contact, VerificationPurpose purpose, String code) {
        Instant now = clock.instant();
        VerificationCode row = codes.findLatestOpenForUpdate(user.getId(), purpose).orElseThrow(VerificationService::invalidCode);
        if (!row.isUsable(now) || !row.getDestination().equals(contact.value())) throw invalidCode();
        row.recordAttempt();
        if (!hasher.matches(row.getId(), code, row.getCodeHash())) {
            codes.saveAndFlush(row);
            throw invalidCode();
        }
        row.consume(now);
        codes.saveAndFlush(row);
    }

    private OutboundMessage message(Contact contact, VerificationPurpose purpose, String code, Instant expiresAt) {
        long minutes = Math.max(1, config.codeTtl().toMinutes());
        String what = purpose == VerificationPurpose.RESET_PASSWORD ? "đặt lại mật khẩu" : "xác minh tài khoản";
        String text = "Mã " + what + " TruckGo của bạn là " + code + " (hiệu lực " + minutes + " phút, đến " + TIME.format(expiresAt)
                + "). Không chia sẻ mã này cho bất kỳ ai, kể cả nhân viên TruckGo.";
        return contact.channel() == OutboundMessage.Channel.EMAIL
                ? OutboundMessage.email(contact.value(), "Mã " + what + " TruckGo: " + code, text, true)
                : OutboundMessage.sms(contact.value(), "TruckGo: " + text, true);
    }

    private Contact throttleRequest(String identifier, String clientIp, String kind) {
        limiter.hit("code-req-ip:" + clientIp, config.codeRequestsPerIpPerHour(), Duration.ofHours(1), TOO_MANY);
        Contact contact = parse(identifier).orElseThrow(() -> new BusinessRuleException(HttpStatus.BAD_REQUEST, "INVALID_IDENTIFIER",
                "Vui lòng nhập email hoặc số điện thoại hợp lệ"));
        limiter.cooldown("code-req:" + kind + ":" + digest(contact.value()), config.resendCooldown(),
                "Vui lòng đợi trước khi yêu cầu mã mới.");
        return contact;
    }

    private void throttleConfirm(String clientIp) {
        limiter.hit("code-confirm-ip:" + clientIp, config.codeConfirmPerIpPer15m(), Duration.ofMinutes(15), TOO_MANY);
    }

    private Optional<User> findUser(Contact contact) {
        return contact.channel() == OutboundMessage.Channel.EMAIL ? users.findByEmail(contact.value()) : users.findByPhone(contact.value());
    }

    private static boolean isVerified(User user, Contact contact) {
        return contact.channel() == OutboundMessage.Channel.EMAIL ? user.isEmailVerified() : user.isPhoneVerified();
    }

    private Optional<Contact> initialContact(User user) {
        if (user.getEmail() != null && messages.available(OutboundMessage.Channel.EMAIL)) return Optional.of(new Contact(user.getEmail(), OutboundMessage.Channel.EMAIL));
        if (user.getPhone() != null && messages.available(OutboundMessage.Channel.SMS)) return Optional.of(new Contact(user.getPhone(), OutboundMessage.Channel.SMS));
        return Optional.empty();
    }

    static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))).substring(0, 32);
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static BusinessRuleException invalidCode() { return new BusinessRuleException(HttpStatus.BAD_REQUEST, "INVALID_CODE", INVALID_CODE); }
}
