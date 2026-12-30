package com.lifeloop.vault;

import com.lifeloop.config.VaultProperties;
import com.lifeloop.security.TokenUtils;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Stores short-lived unwrapped vault DEKs strictly in server memory (never in DB, disk, or logs).
 * Bound to both userId and auth sessionId; zeroes key bytes on lock, logout, or expiry.
 */
@Component
public class VaultUnlockSessionManager {

    private static final class Entry {
        final Long userId;
        final Long authSessionId;
        final byte[] dek;
        volatile Instant expiresAt;

        Entry(Long userId, Long authSessionId, byte[] dek, Instant expiresAt) {
            this.userId = userId;
            this.authSessionId = authSessionId;
            this.dek = dek;
            this.expiresAt = expiresAt;
        }

        void wipe() {
            VaultCryptoService.wipe(dek);
        }
    }

    private final ConcurrentHashMap<String, Entry> entries = new ConcurrentHashMap<>();
    private final Duration unlockTtl;

    public VaultUnlockSessionManager(VaultProperties vaultProperties) {
        this.unlockTtl = Duration.ofMinutes(Math.max(1, vaultProperties.getUnlockTtlMinutes()));
    }

    public record IssuedUnlockToken(String rawToken, Instant expiresAt) {}

    public IssuedUnlockToken create(Long userId, Long authSessionId, byte[] dekBytes) {
        purgeExpired();
        // Replace any previous unlock token for the same user+authSession
        lockForSession(userId, authSessionId);

        String rawToken = TokenUtils.generateOpaqueToken();
        String tokenHash = TokenUtils.sha256Hex(rawToken);
        Instant expiresAt = Instant.now().plus(unlockTtl);
        entries.put(tokenHash, new Entry(userId, authSessionId, Arrays.copyOf(dekBytes, dekBytes.length), expiresAt));
        return new IssuedUnlockToken(rawToken, expiresAt);
    }

    /**
     * Returns a defensive copy of the DEK if the token is valid for this user and auth session.
     * Caller MUST wipe the returned byte[] after use.
     */
    public Optional<byte[]> getDekCopy(String rawToken, Long userId, Long authSessionId) {
        if (rawToken == null || rawToken.isBlank()) return Optional.empty();
        purgeExpired();

        String tokenHash = TokenUtils.sha256Hex(rawToken.trim());
        Entry entry = entries.get(tokenHash);
        if (entry == null) return Optional.empty();

        Instant now = Instant.now();
        if (entry.expiresAt.isBefore(now)
                || !entry.userId.equals(userId)
                || (authSessionId != null && !authSessionId.equals(entry.authSessionId))) {
            if (entry.expiresAt.isBefore(now)) {
                Entry removed = entries.remove(tokenHash);
                if (removed != null) removed.wipe();
            }
            return Optional.empty();
        }

        // Slide TTL on active vault operation
        entry.expiresAt = now.plus(unlockTtl);
        return Optional.of(Arrays.copyOf(entry.dek, entry.dek.length));
    }

    public boolean isUnlocked(String rawToken, Long userId, Long authSessionId) {
        if (rawToken == null || rawToken.isBlank()) return false;
        String tokenHash = TokenUtils.sha256Hex(rawToken.trim());
        Entry entry = entries.get(tokenHash);
        if (entry == null) return false;
        if (entry.expiresAt.isBefore(Instant.now())) {
            Entry removed = entries.remove(tokenHash);
            if (removed != null) removed.wipe();
            return false;
        }
        return entry.userId.equals(userId)
                && (authSessionId == null || authSessionId.equals(entry.authSessionId));
    }

    public Instant getExpiresAt(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) return null;
        Entry entry = entries.get(TokenUtils.sha256Hex(rawToken.trim()));
        return entry != null ? entry.expiresAt : null;
    }

    public void lockToken(String rawToken, Long userId) {
        if (rawToken == null || rawToken.isBlank()) return;
        String tokenHash = TokenUtils.sha256Hex(rawToken.trim());
        Entry existing = entries.get(tokenHash);
        if (existing != null && existing.userId.equals(userId)) {
            Entry removed = entries.remove(tokenHash);
            if (removed != null) removed.wipe();
        }
    }

    public void lockForSession(Long userId, Long authSessionId) {
        Iterator<Map.Entry<String, Entry>> it = entries.entrySet().iterator();
        while (it.hasNext()) {
            Entry e = it.next().getValue();
            if (e.userId.equals(userId) && (authSessionId == null || authSessionId.equals(e.authSessionId))) {
                it.remove();
                e.wipe();
            }
        }
    }

    public void lockAllForUser(Long userId) {
        lockForSession(userId, null);
    }

    private void purgeExpired() {
        Instant now = Instant.now();
        Iterator<Map.Entry<String, Entry>> it = entries.entrySet().iterator();
        while (it.hasNext()) {
            Entry e = it.next().getValue();
            if (e.expiresAt.isBefore(now)) {
                it.remove();
                e.wipe();
            }
        }
    }
}
