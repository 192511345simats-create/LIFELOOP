package com.lifeloop.service.impl;

import com.lifeloop.audit.AuditDomainEvent;
import com.lifeloop.config.SecurityProperties;
import com.lifeloop.dto.AuthRequests.*;
import com.lifeloop.dto.AuthResponses.*;
import com.lifeloop.entity.EmailVerificationToken;
import com.lifeloop.entity.PasswordResetToken;
import com.lifeloop.entity.User;
import com.lifeloop.entity.UserSession;
import com.lifeloop.enums.AuditAction;
import com.lifeloop.exception.AppException;
import com.lifeloop.exception.ConflictException;
import com.lifeloop.exception.ResourceNotFoundException;
import com.lifeloop.exception.UnauthorizedException;
import com.lifeloop.repository.EmailVerificationTokenRepository;
import com.lifeloop.repository.PasswordResetTokenRepository;
import com.lifeloop.repository.UserRepository;
import com.lifeloop.repository.UserSessionRepository;
import com.lifeloop.security.TokenUtils;
import com.lifeloop.service.AuthService;
import com.lifeloop.vault.VaultUnlockSessionManager;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthServiceImpl implements AuthService {

    private final UserRepository userRepository;
    private final UserSessionRepository sessionRepository;
    private final EmailVerificationTokenRepository emailTokenRepository;
    private final PasswordResetTokenRepository resetTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final SecurityProperties securityProperties;
    private final ApplicationEventPublisher eventPublisher;
    private final VaultUnlockSessionManager vaultUnlockSessionManager;

    public AuthServiceImpl(
            UserRepository userRepository,
            UserSessionRepository sessionRepository,
            EmailVerificationTokenRepository emailTokenRepository,
            PasswordResetTokenRepository resetTokenRepository,
            PasswordEncoder passwordEncoder,
            SecurityProperties securityProperties,
            ApplicationEventPublisher eventPublisher,
            VaultUnlockSessionManager vaultUnlockSessionManager
    ) {
        this.userRepository = userRepository;
        this.sessionRepository = sessionRepository;
        this.emailTokenRepository = emailTokenRepository;
        this.resetTokenRepository = resetTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.securityProperties = securityProperties;
        this.eventPublisher = eventPublisher;
        this.vaultUnlockSessionManager = vaultUnlockSessionManager;
    }

    @Override
    @Transactional
    public RegisterResponse register(RegisterRequest request, String ipAddress) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new ConflictException("An account with this email already exists.");
        }

        User user = new User();
        user.setFullName(request.fullName().trim());
        user.setEmail(normalizedEmail);
        user.setMobileNumber(normalizeOptional(request.mobileNumber()));
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setEmailVerified(false);
        user.setEnabled(true);
        user = userRepository.save(user);

        String rawToken = TokenUtils.generateOpaqueToken();
        EmailVerificationToken verificationToken = new EmailVerificationToken();
        verificationToken.setUser(user);
        verificationToken.setTokenHash(TokenUtils.sha256Hex(rawToken));
        verificationToken.setExpiresAt(Instant.now().plus(Duration.ofHours(24)));
        emailTokenRepository.save(verificationToken);

        eventPublisher.publishEvent(new AuditDomainEvent(
                user.getId(), AuditAction.USER_REGISTERED, "User", String.valueOf(user.getId()), ipAddress, "Account created"
        ));

        String devToken = securityProperties.isExposeDevTokens() ? rawToken : null;
        return new RegisterResponse(
                UserDto.from(user),
                "Account created successfully. Please verify your email to continue.",
                devToken
        );
    }

    @Override
    @Transactional(noRollbackFor = {UnauthorizedException.class, AppException.class})
    public AuthSessionResult login(LoginRequest request, String ipAddress, String userAgent) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        Instant now = Instant.now();

        User user = userRepository.findByEmailIgnoreCase(normalizedEmail).orElse(null);
        if (user == null || !user.isEnabled()) {
            eventPublisher.publishEvent(new AuditDomainEvent(
                    null, AuditAction.LOGIN_FAILED, "User", null, ipAddress, "Invalid credentials"
            ));
            throw new UnauthorizedException("Invalid email or password.");
        }

        if (user.isCurrentlyLocked(now)) {
            eventPublisher.publishEvent(new AuditDomainEvent(
                    user.getId(), AuditAction.LOGIN_FAILED, "User", String.valueOf(user.getId()), ipAddress, "Account temporarily locked"
            ));
            throw new AppException("Account temporarily locked due to too many failed attempts. Please try again later.", HttpStatus.LOCKED);
        }

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            int failures = user.getFailedLoginCount() + 1;
            user.setFailedLoginCount(failures);
            if (failures >= securityProperties.getMaxFailedLogins()) {
                user.setLockedUntil(now.plus(Duration.ofMinutes(securityProperties.getLockoutMinutes())));
                eventPublisher.publishEvent(new AuditDomainEvent(
                        user.getId(), AuditAction.ACCOUNT_LOCKED, "User", String.valueOf(user.getId()), ipAddress, "Max failed logins reached"
                ));
            } else {
                eventPublisher.publishEvent(new AuditDomainEvent(
                        user.getId(), AuditAction.LOGIN_FAILED, "User", String.valueOf(user.getId()), ipAddress, "Invalid password"
                ));
            }
            userRepository.save(user);
            throw new UnauthorizedException("Invalid email or password.");
        }

        // Successful login: reset lock counters
        user.setFailedLoginCount(0);
        user.setLockedUntil(null);
        userRepository.save(user);

        Duration ttl = request.rememberMe()
                ? Duration.ofDays(securityProperties.getRememberMeTtlDays())
                : Duration.ofHours(securityProperties.getSessionTtlHours());

        String rawSessionToken = TokenUtils.generateOpaqueToken();
        UserSession session = new UserSession();
        session.setUser(user);
        session.setTokenHash(TokenUtils.sha256Hex(rawSessionToken));
        session.setUserAgent(truncate(userAgent, 255));
        session.setIpAddress(truncate(ipAddress, 64));
        session.setRememberMe(request.rememberMe());
        session.setExpiresAt(now.plus(ttl));
        session.setLastActiveAt(now);
        sessionRepository.save(session);

        eventPublisher.publishEvent(new AuditDomainEvent(
                user.getId(), AuditAction.LOGIN_SUCCESS, "UserSession", String.valueOf(session.getId()), ipAddress,
                request.rememberMe() ? "Remember-me session created" : "Session created"
        ));

        return new AuthSessionResult(UserDto.from(user), rawSessionToken, ttl.toSeconds());
    }

    @Override
    @Transactional
    public void logout(Long sessionId, Long userId, String ipAddress) {
        if (sessionId != null && userId != null) {
            vaultUnlockSessionManager.lockForSession(userId, sessionId);
            sessionRepository.findByIdAndUserId(sessionId, userId).ifPresent(session -> {
                session.setRevoked(true);
                sessionRepository.save(session);
                eventPublisher.publishEvent(new AuditDomainEvent(
                        userId, AuditAction.LOGOUT, "UserSession", String.valueOf(sessionId), ipAddress, "User signed out"
                ));
            });
        }
    }

    @Override
    @Transactional(readOnly = true)
    public UserDto getCurrentUser(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("Authentication required"));
        return UserDto.from(user);
    }

    @Override
    @Transactional(readOnly = true)
    public List<SessionDto> getActiveSessions(Long userId, Long currentSessionId) {
        return sessionRepository
                .findByUserIdAndRevokedFalseAndExpiresAtAfterOrderByLastActiveAtDesc(userId, Instant.now())
                .stream()
                .map(s -> SessionDto.from(s, currentSessionId))
                .toList();
    }

    @Override
    @Transactional
    public void revokeSession(Long userId, Long sessionIdToRevoke, String ipAddress) {
        UserSession session = sessionRepository.findByIdAndUserId(sessionIdToRevoke, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Session not found."));
        session.setRevoked(true);
        sessionRepository.save(session);
        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.SESSION_REVOKED, "UserSession", String.valueOf(sessionIdToRevoke), ipAddress, "Session revoked by owner"
        ));
    }

    @Override
    @Transactional
    public MessageResponse verifyEmail(VerifyEmailRequest request, String ipAddress) {
        String tokenHash = TokenUtils.sha256Hex(request.token().trim());
        EmailVerificationToken token = emailTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new AppException("Invalid or expired verification token.", HttpStatus.BAD_REQUEST));
        if (!token.isValidAt(Instant.now())) {
            throw new AppException("Invalid or expired verification token.", HttpStatus.BAD_REQUEST);
        }
        token.setUsed(true);
        User user = token.getUser();
        user.setEmailVerified(true);
        emailTokenRepository.save(token);
        userRepository.save(user);

        eventPublisher.publishEvent(new AuditDomainEvent(
                user.getId(), AuditAction.EMAIL_VERIFIED, "User", String.valueOf(user.getId()), ipAddress, "Email verified"
        ));
        return MessageResponse.ok("Email verified successfully.");
    }

    @Override
    @Transactional
    public MessageResponse forgotPassword(ForgotPasswordRequest request, String ipAddress) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        String devToken = null;

        User user = userRepository.findByEmailIgnoreCase(normalizedEmail).orElse(null);
        if (user != null && user.isEnabled()) {
            String rawToken = TokenUtils.generateOpaqueToken();
            PasswordResetToken resetToken = new PasswordResetToken();
            resetToken.setUser(user);
            resetToken.setTokenHash(TokenUtils.sha256Hex(rawToken));
            resetToken.setExpiresAt(Instant.now().plus(Duration.ofMinutes(30)));
            resetTokenRepository.save(resetToken);

            eventPublisher.publishEvent(new AuditDomainEvent(
                    user.getId(), AuditAction.PASSWORD_RESET_REQUESTED, "User", String.valueOf(user.getId()), ipAddress, "Password reset token issued"
            ));
            if (securityProperties.isExposeDevTokens()) {
                devToken = rawToken;
            }
        }

        // Generic message prevents account enumeration
        return new MessageResponse(
                "If an account exists for that email, password reset instructions have been prepared.",
                devToken
        );
    }

    @Override
    @Transactional
    public MessageResponse resetPassword(ResetPasswordRequest request, String ipAddress) {
        String tokenHash = TokenUtils.sha256Hex(request.token().trim());
        PasswordResetToken resetToken = resetTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new AppException("Invalid or expired reset token.", HttpStatus.BAD_REQUEST));
        if (!resetToken.isValidAt(Instant.now())) {
            throw new AppException("Invalid or expired reset token.", HttpStatus.BAD_REQUEST);
        }

        User user = resetToken.getUser();
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        user.setFailedLoginCount(0);
        user.setLockedUntil(null);
        resetToken.setUsed(true);

        userRepository.save(user);
        resetTokenRepository.save(resetToken);
        sessionRepository.revokeAllForUser(user.getId());
        vaultUnlockSessionManager.lockAllForUser(user.getId());

        eventPublisher.publishEvent(new AuditDomainEvent(
                user.getId(), AuditAction.PASSWORD_RESET_COMPLETED, "User", String.valueOf(user.getId()), ipAddress, "Password reset; sessions revoked"
        ));
        return MessageResponse.ok("Password reset successfully. Please sign in with your new password.");
    }

    @Override
    @Transactional
    public MessageResponse changePassword(Long userId, Long currentSessionId, ChangePasswordRequest request, String ipAddress) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("Authentication required"));

        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new AppException("Current password is incorrect.", HttpStatus.BAD_REQUEST);
        }

        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        userRepository.save(user);

        // Revoke all other active sessions on password change
        List<UserSession> sessions = sessionRepository
                .findByUserIdAndRevokedFalseAndExpiresAtAfterOrderByLastActiveAtDesc(userId, Instant.now());
        for (UserSession s : sessions) {
            if (!s.getId().equals(currentSessionId)) {
                s.setRevoked(true);
                sessionRepository.save(s);
            }
        }

        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.PASSWORD_CHANGED, "User", String.valueOf(userId), ipAddress, "Password updated"
        ));
        return MessageResponse.ok("Password updated successfully.");
    }

    private static String normalizeOptional(String value) {
        if (value == null || value.isBlank()) return null;
        return value.trim();
    }

    private static String truncate(String value, int maxLen) {
        if (value == null) return null;
        return value.length() <= maxLen ? value : value.substring(0, maxLen);
    }
}
