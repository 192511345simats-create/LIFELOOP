package com.lifeloop.controller;

import com.lifeloop.config.SecurityProperties;
import com.lifeloop.dto.AuthRequests.*;
import com.lifeloop.dto.AuthResponses.*;
import com.lifeloop.security.SecurityUtils;
import com.lifeloop.security.UserPrincipal;
import com.lifeloop.service.AuthService;
import com.lifeloop.service.AuthService.AuthSessionResult;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final SecurityProperties securityProperties;

    public AuthController(AuthService authService, SecurityProperties securityProperties) {
        this.authService = authService;
        this.securityProperties = securityProperties;
    }

    @GetMapping("/csrf")
    public ResponseEntity<Map<String, String>> csrf(CsrfToken token) {
        return ResponseEntity.ok(Map.of("token", token.getToken()));
    }

    @PostMapping("/register")
    public ResponseEntity<RegisterResponse> register(
            @Valid @RequestBody RegisterRequest request,
            HttpServletRequest httpRequest
    ) {
        RegisterResponse response = authService.register(request, httpRequest.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        AuthSessionResult result = authService.login(
                request,
                httpRequest.getRemoteAddr(),
                httpRequest.getHeader(HttpHeaders.USER_AGENT)
        );
        ResponseCookie cookie = buildSessionCookie(result.rawSessionToken(), result.maxAgeSeconds());
        httpResponse.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
        return ResponseEntity.ok(new AuthResponse(result.user(), "Signed in successfully."));
    }

    @PostMapping("/logout")
    public ResponseEntity<MessageResponse> logout(
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        UserPrincipal principal = SecurityUtils.requireCurrentUser();
        authService.logout(principal.getSessionId(), principal.getId(), httpRequest.getRemoteAddr());
        ResponseCookie cleared = buildSessionCookie("", 0);
        httpResponse.addHeader(HttpHeaders.SET_COOKIE, cleared.toString());
        return ResponseEntity.ok(MessageResponse.ok("Signed out successfully."));
    }

    @GetMapping("/me")
    public ResponseEntity<AuthResponse> me() {
        Long userId = SecurityUtils.requireCurrentUserId();
        return ResponseEntity.ok(new AuthResponse(authService.getCurrentUser(userId), "Authenticated"));
    }

    @GetMapping("/sessions")
    public ResponseEntity<List<SessionDto>> sessions() {
        UserPrincipal principal = SecurityUtils.requireCurrentUser();
        return ResponseEntity.ok(authService.getActiveSessions(principal.getId(), principal.getSessionId()));
    }

    @DeleteMapping("/sessions/{sessionId}")
    public ResponseEntity<MessageResponse> revokeSession(
            @PathVariable Long sessionId,
            HttpServletRequest httpRequest
    ) {
        Long userId = SecurityUtils.requireCurrentUserId();
        authService.revokeSession(userId, sessionId, httpRequest.getRemoteAddr());
        return ResponseEntity.ok(MessageResponse.ok("Session revoked."));
    }

    @PostMapping("/verify-email")
    public ResponseEntity<MessageResponse> verifyEmail(
            @Valid @RequestBody VerifyEmailRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(authService.verifyEmail(request, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<MessageResponse> forgotPassword(
            @Valid @RequestBody ForgotPasswordRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(authService.forgotPassword(request, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/reset-password")
    public ResponseEntity<MessageResponse> resetPassword(
            @Valid @RequestBody ResetPasswordRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(authService.resetPassword(request, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/change-password")
    public ResponseEntity<MessageResponse> changePassword(
            @Valid @RequestBody ChangePasswordRequest request,
            HttpServletRequest httpRequest
    ) {
        UserPrincipal principal = SecurityUtils.requireCurrentUser();
        return ResponseEntity.ok(authService.changePassword(
                principal.getId(), principal.getSessionId(), request, httpRequest.getRemoteAddr()
        ));
    }

    private ResponseCookie buildSessionCookie(String value, long maxAgeSeconds) {
        return ResponseCookie.from(securityProperties.getSessionCookieName(), value)
                .httpOnly(true)
                .secure(securityProperties.isSessionCookieSecure())
                .sameSite("Lax")
                .path("/")
                .maxAge(maxAgeSeconds)
                .build();
    }
}
