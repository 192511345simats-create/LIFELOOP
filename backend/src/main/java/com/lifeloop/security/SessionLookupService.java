package com.lifeloop.security;

import com.lifeloop.entity.UserSession;
import com.lifeloop.repository.UserSessionRepository;
import java.time.Instant;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Resolves and touches valid persisted sessions in a short-lived transaction
 * so filters never hold database transactions open during downstream execution.
 */
@Service
public class SessionLookupService {

    private final UserSessionRepository sessionRepository;

    public SessionLookupService(UserSessionRepository sessionRepository) {
        this.sessionRepository = sessionRepository;
    }

    @Transactional
    public Optional<UserPrincipal> resolvePrincipal(String rawToken) {
        String tokenHash = TokenUtils.sha256Hex(rawToken);
        Instant now = Instant.now();

        return sessionRepository.findByTokenHash(tokenHash)
                .filter(session -> session.isValidAt(now) && session.getUser().isEnabled())
                .map(session -> {
                    session.setLastActiveAt(now);
                    return new UserPrincipal(session.getUser(), session.getId());
                });
    }
}
