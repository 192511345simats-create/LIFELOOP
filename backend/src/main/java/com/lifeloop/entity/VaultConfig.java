package com.lifeloop.entity;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * Per-user Password Vault cryptographic configuration using envelope encryption.
 * Never stores plaintext master passwords or unwrapped encryption keys.
 */
@Entity
@Table(name = "vault_configs")
public class VaultConfig extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    @Column(name = "kdf_salt", nullable = false, length = 64)
    private String kdfSalt;

    @Column(name = "kdf_memory_kb", nullable = false)
    private int kdfMemoryKb;

    @Column(name = "kdf_iterations", nullable = false)
    private int kdfIterations;

    @Column(name = "kdf_parallelism", nullable = false)
    private int kdfParallelism;

    @Column(name = "wrapped_dek_ciphertext", nullable = false, length = 255)
    private String wrappedDekCiphertext;

    @Column(name = "wrapped_dek_nonce", nullable = false, length = 64)
    private String wrappedDekNonce;

    @Column(name = "failed_unlock_count", nullable = false)
    private int failedUnlockCount = 0;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    public boolean isCurrentlyLocked(Instant now) {
        return lockedUntil != null && lockedUntil.isAfter(now);
    }

    public Long getId() { return id; }
    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }
    public String getKdfSalt() { return kdfSalt; }
    public void setKdfSalt(String kdfSalt) { this.kdfSalt = kdfSalt; }
    public int getKdfMemoryKb() { return kdfMemoryKb; }
    public void setKdfMemoryKb(int kdfMemoryKb) { this.kdfMemoryKb = kdfMemoryKb; }
    public int getKdfIterations() { return kdfIterations; }
    public void setKdfIterations(int kdfIterations) { this.kdfIterations = kdfIterations; }
    public int getKdfParallelism() { return kdfParallelism; }
    public void setKdfParallelism(int kdfParallelism) { this.kdfParallelism = kdfParallelism; }
    public String getWrappedDekCiphertext() { return wrappedDekCiphertext; }
    public void setWrappedDekCiphertext(String wrappedDekCiphertext) { this.wrappedDekCiphertext = wrappedDekCiphertext; }
    public String getWrappedDekNonce() { return wrappedDekNonce; }
    public void setWrappedDekNonce(String wrappedDekNonce) { this.wrappedDekNonce = wrappedDekNonce; }
    public int getFailedUnlockCount() { return failedUnlockCount; }
    public void setFailedUnlockCount(int failedUnlockCount) { this.failedUnlockCount = failedUnlockCount; }
    public Instant getLockedUntil() { return lockedUntil; }
    public void setLockedUntil(Instant lockedUntil) { this.lockedUntil = lockedUntil; }
}
