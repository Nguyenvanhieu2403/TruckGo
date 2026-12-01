package com.truckgo.account;

import com.truckgo.auth.AuthSession;
import com.truckgo.auth.AuthSessionRepository;
import com.truckgo.auth.SessionRevokeReason;
import com.truckgo.common.exception.ResourceNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Signed-in devices. A device is a refresh-token family; each rotation adds a row but the family id stays the same.
 * Revoking a family signs that device out at once: its refresh token stops working and, because
 * {@code JwtUserConverter} checks the family on every request, so does its access token.
 */
@Service
public class SessionService {
    private static final Logger log = LoggerFactory.getLogger(SessionService.class);
    private final AuthSessionRepository sessions;
    private final AccountProperties config;
    private final Clock clock;

    public SessionService(AuthSessionRepository sessions, AccountProperties config, Clock clock) {
        this.sessions = sessions;
        this.config = config;
        this.clock = clock;
    }

    public record DeviceSession(UUID id, String userAgent, Instant signedInAt, Instant lastActiveAt, Instant expiresAt, boolean current) { }

    @Transactional(readOnly = true)
    public List<DeviceSession> list(UUID userId, UUID currentFamily) {
        List<DeviceSession> result = new ArrayList<>();
        for (AuthSession live : sessions.findLiveByUser(userId, clock.instant())) {
            if (result.stream().anyMatch(d -> d.id().equals(live.getFamilyId()))) continue;
            Instant started = sessions.familyStartedAt(live.getFamilyId());
            Instant lastActive = live.getLastUsedAt() != null ? live.getLastUsedAt() : live.getCreatedAt();
            result.add(new DeviceSession(live.getFamilyId(), live.getUserAgent(), started, lastActive, live.getExpiresAt(), live.getFamilyId().equals(currentFamily)));
        }
        return result;
    }

    @Transactional
    public void revoke(UUID userId, UUID familyId) {
        int revoked = sessions.revokeFamilyOfUser(userId, familyId, SessionRevokeReason.USER_REVOKED, clock.instant());
        if (revoked == 0) throw new ResourceNotFoundException("Không tìm thấy phiên đăng nhập");
        log.info("Session revoked by user userId={} familyId={}", userId, familyId);
    }

    @Transactional
    public int revokeOthers(UUID userId, UUID keepFamily) {
        return sessions.revokeAllForUserExceptFamily(userId, keepFamily, SessionRevokeReason.USER_REVOKED, clock.instant());
    }

    /** Keeps at most {@code maxSessions} devices; the least recently signed-in ones beyond that are signed out. */
    @Transactional
    public int enforceLimit(UUID userId, UUID newFamily) {
        int max = config.maxSessions();
        if (max <= 0) return 0;
        List<UUID> families = new ArrayList<>();
        for (AuthSession live : sessions.findLiveByUser(userId, clock.instant()))
            if (!families.contains(live.getFamilyId())) families.add(live.getFamilyId());
        families.remove(newFamily);
        families.add(0, newFamily);
        int revoked = 0;
        Instant now = clock.instant();
        for (UUID family : families.subList(Math.min(max, families.size()), families.size()))
            revoked += sessions.revokeFamilyOfUser(userId, family, SessionRevokeReason.SESSION_LIMIT, now) > 0 ? 1 : 0;
        if (revoked > 0) log.info("Session limit signed out {} device(s) userId={}", revoked, userId);
        return revoked;
    }

    public boolean isLive(UUID familyId) { return sessions.isFamilyLive(familyId, clock.instant()); }
}
