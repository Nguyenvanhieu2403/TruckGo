package com.truckgo.auth.dto;

import com.truckgo.common.domain.VerificationStatus;
import com.truckgo.user.dto.UserResponse;

/**
 * verificationRequired: the account must confirm a code before signing in. When it is true, {@code user} may be null
 * (the response deliberately does not reveal whether the e-mail/phone was already registered).
 */
public record RegistrationResponse(UserResponse user, VerificationStatus driverVerificationStatus, boolean verificationRequired) {
    public RegistrationResponse(UserResponse user, VerificationStatus driverVerificationStatus) { this(user, driverVerificationStatus, false); }
}
