package com.lifeloop.service;

import com.lifeloop.dto.AuthRequests.*;
import com.lifeloop.dto.AuthResponses.*;
import java.util.List;

public interface AuthService {
    RegisterResponse register(RegisterRequest request, String ipAddress);
    AuthSessionResult login(LoginRequest request, String ipAddress, String userAgent);
    void logout(Long sessionId, Long userId, String ipAddress);
    UserDto getCurrentUser(Long userId);
    List<SessionDto> getActiveSessions(Long userId, Long currentSessionId);
    void revokeSession(Long userId, Long sessionIdToRevoke, String ipAddress);
    MessageResponse verifyEmail(VerifyEmailRequest request, String ipAddress);
    MessageResponse forgotPassword(ForgotPasswordRequest request, String ipAddress);
    MessageResponse resetPassword(ResetPasswordRequest request, String ipAddress);
    MessageResponse changePassword(Long userId, Long currentSessionId, ChangePasswordRequest request, String ipAddress);

    record AuthSessionResult(UserDto user, String rawSessionToken, long maxAgeSeconds) {}
}
