package com.lifeloop.dto;

import com.lifeloop.entity.User;
import com.lifeloop.entity.UserSession;
import java.time.Instant;

public class AuthResponses {

    public record UserDto(
            Long id,
            String fullName,
            String email,
            String mobileNumber,
            String role,
            String preferredLanguage,
            String timezone,
            boolean emailVerified,
            Instant createdAt
    ) {
        public static UserDto from(User user) {
            return new UserDto(
                    user.getId(),
                    user.getFullName(),
                    user.getEmail(),
                    user.getMobileNumber(),
                    user.getRole().name(),
                    user.getPreferredLanguage(),
                    user.getTimezone(),
                    user.isEmailVerified(),
                    user.getCreatedAt()
            );
        }
    }

    public record AuthResponse(UserDto user, String message) {}

    public record RegisterResponse(UserDto user, String message, String devVerificationToken) {}

    public record MessageResponse(String message, String devToken) {
        public static MessageResponse ok(String message) {
            return new MessageResponse(message, null);
        }
    }

    public record SessionDto(
            Long id,
            String userAgent,
            String ipAddress,
            boolean rememberMe,
            boolean current,
            Instant lastActiveAt,
            Instant expiresAt,
            Instant createdAt
    ) {
        public static SessionDto from(UserSession session, Long currentSessionId) {
            return new SessionDto(
                    session.getId(),
                    session.getUserAgent(),
                    session.getIpAddress(),
                    session.isRememberMe(),
                    session.getId().equals(currentSessionId),
                    session.getLastActiveAt(),
                    session.getExpiresAt(),
                    session.getCreatedAt()
            );
        }
    }
}
