package com.truckgo.account;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * requireVerification: new accounts start PENDING_VERIFICATION and must confirm their e-mail or phone before signing
 * in; it also hides whether an e-mail/phone is already registered. maxSessions: signed-in devices per account (the
 * oldest is signed out beyond it; 0 = unlimited). codeSecret: HMAC key for codes (defaults to one derived from
 * JWT_SECRET).
 */
@ConfigurationProperties("app.account")
public record AccountProperties(boolean requireVerification, Duration codeTtl, int codeMaxAttempts, Duration resendCooldown,
                                int maxCodesPerHour, int maxSessions, String codeSecret, int registerPerIpPerHour,
                                int codeRequestsPerIpPerHour, int codeConfirmPerIpPer15m) {
    public AccountProperties {
        if (codeTtl == null) codeTtl = Duration.ofMinutes(10);
        if (codeMaxAttempts <= 0) codeMaxAttempts = 5;
        if (resendCooldown == null) resendCooldown = Duration.ofSeconds(60);
        if (maxCodesPerHour <= 0) maxCodesPerHour = 5;
    }
}
