package com.lifeloop.repository;

import com.lifeloop.entity.UserSession;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserSessionRepository extends JpaRepository<UserSession, Long> {
    Optional<UserSession> findByTokenHash(String tokenHash);
    Optional<UserSession> findByIdAndUserId(Long id, Long userId);
    List<UserSession> findByUserIdAndRevokedFalseAndExpiresAtAfterOrderByLastActiveAtDesc(Long userId, Instant now);

    @Modifying
    @Query("UPDATE UserSession s SET s.revoked = true WHERE s.user.id = :userId AND s.revoked = false")
    int revokeAllForUser(@Param("userId") Long userId);
}
