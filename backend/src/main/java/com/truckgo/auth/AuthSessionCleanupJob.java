package com.truckgo.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Removes refresh sessions that expired more than {@code app.security.session-cleanup.retention} ago. Only expiry
 * decides: a rotated or revoked session is kept until it expires too, so reuse detection keeps working for the whole
 * lifetime of a token. Runs in small batches (each its own transaction) and is safe on several instances.
 */
@Component
@ConditionalOnProperty(value = "app.security.session-cleanup.enabled", havingValue = "true", matchIfMissing = true)
public class AuthSessionCleanupJob {
    private static final Logger log = LoggerFactory.getLogger(AuthSessionCleanupJob.class);
    private static final int MAX_BATCHES_PER_RUN = 50;

    private final AuthSessionCleaner cleaner;
    private final Clock clock;
    private final Duration retention;
    private final int batchSize;

    public AuthSessionCleanupJob(AuthSessionCleaner cleaner, Clock clock,
                                 @Value("${app.security.session-cleanup.retention:30d}") Duration retention,
                                 @Value("${app.security.session-cleanup.batch-size:500}") int batchSize) {
        if (retention.isNegative()) throw new IllegalArgumentException("session-cleanup.retention must not be negative");
        if (batchSize < 1) throw new IllegalArgumentException("session-cleanup.batch-size must be at least 1");
        this.cleaner = cleaner;
        this.clock = clock;
        this.retention = retention;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${app.security.session-cleanup.interval:6h}", initialDelayString = "${app.security.session-cleanup.initial-delay:10m}")
    public void run() {
        int total = cleanup();
        if (total > 0) log.info("Session cleanup removed {} expired refresh sessions", total);
    }

    /** Returns the number of deleted sessions; stops after a bounded number of batches per run. */
    int cleanup() {
        Instant cutoff = clock.instant().minus(retention);
        int total = 0;
        for (int i = 0; i < MAX_BATCHES_PER_RUN; i++) {
            int deleted;
            try {
                deleted = cleaner.deleteBatch(cutoff, batchSize);
            } catch (RuntimeException ex) {
                log.error("Session cleanup batch failed: {}", ex.toString());
                break;
            }
            total += deleted;
            if (deleted < batchSize) break;
        }
        return total;
    }
}
