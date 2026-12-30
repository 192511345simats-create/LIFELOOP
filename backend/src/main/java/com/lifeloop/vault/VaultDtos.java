package com.lifeloop.vault;

import com.lifeloop.entity.VaultCredential;
import com.lifeloop.enums.VaultCategory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/**
 * DTOs for the Secure Password Vault.
 * Override toString() on sensitive records so credentials/master passwords can never leak in logs.
 */
public class VaultDtos {

    public record VaultStatusResponse(
            boolean configured,
            boolean unlocked,
            boolean lockedOut,
            Instant lockedUntil,
            Instant unlockExpiresAt,
            long credentialCount,
            long reusedPasswordCount,
            long unlockTtlMinutes
    ) {}

    public record VaultSetupRequest(
            @NotBlank(message = "Master password is required.")
            @Size(min = 10, max = 128, message = "Master password must be at least 10 characters long.")
            String masterPassword
    ) {
        @Override
        public String toString() {
            return "VaultSetupRequest[REDACTED]";
        }
    }

    public record VaultUnlockRequest(
            @NotBlank(message = "Master password is required.")
            @Size(max = 128, message = "Invalid master password.")
            String masterPassword
    ) {
        @Override
        public String toString() {
            return "VaultUnlockRequest[REDACTED]";
        }
    }

    public record VaultUnlockResponse(
            boolean unlocked,
            String unlockToken,
            Instant expiresAt,
            String message
    ) {
        @Override
        public String toString() {
            return "VaultUnlockResponse[unlocked=" + unlocked + ", unlockToken=REDACTED]";
        }
    }

    public record VaultRevealRequest(
            @NotBlank(message = "Master password is required to reveal or copy this credential.")
            @Size(max = 128, message = "Invalid master password.")
            String masterPassword
    ) {
        @Override
        public String toString() {
            return "VaultRevealRequest[REDACTED]";
        }
    }

    public record VaultCredentialSaveRequest(
            @NotBlank(message = "Website or service name is required.")
            @Size(max = 150, message = "Service name must be at most 150 characters.")
            String serviceName,

            @Size(max = 150, message = "App name must be at most 150 characters.")
            String appName,

            VaultCategory category,

            @Size(max = 250, message = "Username is too long.")
            String username,

            @Size(max = 250, message = "Email is too long.")
            String email,

            @Size(max = 500, message = "URL is too long.")
            String url,

            @NotBlank(message = "Password is required.")
            @Size(max = 500, message = "Password is too long.")
            String password,

            @Size(max = 4000, message = "Notes are too long.")
            String notes,

            // Optional fallback when not supplying X-Vault-Token header
            @Size(max = 128, message = "Invalid master password.")
            String masterPassword
    ) {
        @Override
        public String toString() {
            return "VaultCredentialSaveRequest[serviceName=" + serviceName + ", secrets=REDACTED]";
        }
    }

    /**
     * Metadata-only DTO returned by ordinary list/search APIs.
     * NEVER contains decrypted usernames, emails, URLs, passwords, or notes.
     */
    public record VaultCredentialSummary(
            Long id,
            String serviceName,
            String appName,
            VaultCategory category,
            boolean hasUsername,
            boolean hasEmail,
            boolean hasUrl,
            boolean hasNotes,
            int passwordStrength,
            boolean reusedPassword,
            Instant createdAt,
            Instant updatedAt
    ) {
        public static VaultCredentialSummary from(VaultCredential c, boolean reused) {
            return new VaultCredentialSummary(
                    c.getId(),
                    c.getServiceName(),
                    c.getAppName(),
                    c.getCategory(),
                    c.getUsernameCiphertext() != null,
                    c.getEmailCiphertext() != null,
                    c.getUrlCiphertext() != null,
                    c.getNotesCiphertext() != null,
                    c.getPasswordStrength(),
                    reused,
                    c.getCreatedAt(),
                    c.getUpdatedAt()
            );
        }
    }

    /**
     * Decrypted credential DTO returned ONLY after explicit master-password re-authentication.
     */
    public record VaultCredentialDecrypted(
            Long id,
            String serviceName,
            String appName,
            VaultCategory category,
            String username,
            String email,
            String url,
            String password,
            String notes,
            int passwordStrength,
            Instant createdAt,
            Instant updatedAt
    ) {
        @Override
        public String toString() {
            return "VaultCredentialDecrypted[id=" + id + ", serviceName=" + serviceName + ", secrets=REDACTED]";
        }
    }
}
