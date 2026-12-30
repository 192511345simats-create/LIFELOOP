package com.lifeloop.security;

import com.lifeloop.config.SecurityProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authenticates requests using the opaque HTTP-only LIFELOOP session cookie,
 * verifying its SHA-256 hash against the persisted `user_sessions` table.
 */
@Component
public class SessionAuthenticationFilter extends OncePerRequestFilter {

    private final SessionLookupService sessionLookupService;
    private final SecurityProperties securityProperties;

    public SessionAuthenticationFilter(
            SessionLookupService sessionLookupService,
            SecurityProperties securityProperties
    ) {
        this.sessionLookupService = sessionLookupService;
        this.securityProperties = securityProperties;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (SecurityContextHolder.getContext().getAuthentication() == null) {
            extractSessionCookie(request).ifPresent(rawToken ->
                    sessionLookupService.resolvePrincipal(rawToken).ifPresent(principal -> {
                        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                                principal, null, principal.getAuthorities()
                        );
                        auth.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                        SecurityContextHolder.getContext().setAuthentication(auth);
                    })
            );
        }
        filterChain.doFilter(request, response);
    }

    private Optional<String> extractSessionCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) return Optional.empty();
        String targetName = securityProperties.getSessionCookieName();
        for (Cookie cookie : cookies) {
            if (targetName.equals(cookie.getName()) && cookie.getValue() != null && !cookie.getValue().isBlank()) {
                return Optional.of(cookie.getValue());
            }
        }
        return Optional.empty();
    }
}
