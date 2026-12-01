package com.truckgo.user.dto;

import com.truckgo.user.User;
import com.truckgo.user.UserRole;
import com.truckgo.user.UserStatus;

import java.time.Instant;
import java.util.UUID;

/** avatarVersion: null without a profile photo, otherwise changes whenever it does (use it to bust image caches). */
public record UserResponse(UUID id, String fullName, String email, String phone, UserRole role, UserStatus status,
                           boolean emailVerified, boolean phoneVerified, Instant createdAt, Instant lastLoginAt, Long avatarVersion) {
    public static UserResponse from(User user) {
        return new UserResponse(user.getId(), user.getFullName(), user.getEmail(), user.getPhone(), user.getRole(), user.getStatus(),
                user.isEmailVerified(), user.isPhoneVerified(), user.getCreatedAt(), user.getLastLoginAt(),
                user.getAvatarUpdatedAt() == null ? null : user.getAvatarUpdatedAt().toEpochMilli());
    }
}
