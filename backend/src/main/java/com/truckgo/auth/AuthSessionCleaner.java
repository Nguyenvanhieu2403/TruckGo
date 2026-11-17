package com.truckgo.auth;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Deletes one batch of long-expired refresh sessions in its own transaction. */
@Service
public class AuthSessionCleaner {
    private final AuthSessionRepository sessions;

    public AuthSessionCleaner(AuthSessionRepository sessions) {
        this.sessions = sessions;
    }

    @Transactional
    public int deleteBatch(Instant cutoff, int limit) {
        List<UUID> ids = sessions.findExpiredBefore(cutoff, PageRequest.of(0, limit));
        if (ids.isEmpty()) return 0;
        sessions.detachReplacedBy(ids);
        return sessions.deleteByIds(ids);
    }
}
