package com.truckgo.account;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;

/** Deletes verification codes a day after they expired (they are useless by then and hold contact data). */
@Component
class VerificationCodeCleanupJob {
    private static final Logger log = LoggerFactory.getLogger(VerificationCodeCleanupJob.class);
    private final VerificationService verification;

    VerificationCodeCleanupJob(VerificationService verification) { this.verification = verification; }

    @Scheduled(fixedDelayString = "${app.account.cleanup-interval:6h}", initialDelayString = "${app.account.cleanup-initial-delay:5m}")
    void run() {
        try {
            int deleted = verification.deleteExpired(Duration.ofDays(1));
            if (deleted > 0) log.info("Deleted {} expired verification codes", deleted);
        } catch (RuntimeException ex) {
            log.warn("Verification code cleanup failed: {}", ex.getClass().getSimpleName());
        }
    }
}
