package com.lifeloop.vault;

import com.lifeloop.audit.AuditDomainEvent;
import com.lifeloop.config.VaultProperties;
import com.lifeloop.entity.User;
import com.lifeloop.entity.VaultConfig;
import com.lifeloop.entity.VaultCredential;
import com.lifeloop.enums.AuditAction;
import com.lifeloop.enums.VaultCategory;
import com.lifeloop.exception.AppException;
import com.lifeloop.exception.ConflictException;
import com.lifeloop.exception.ResourceNotFoundException;
import com.lifeloop.exception.UnauthorizedException;
import com.lifeloop.repository.UserRepository;
import com.lifeloop.repository.VaultConfigRepository;
import com.lifeloop.repository.VaultCredentialRepository;
import com.lifeloop.vault.VaultCryptoService.EncryptedField;
import com.lifeloop.vault.VaultDtos.*;
import com.lifeloop.vault.VaultUnlockSessionManager.IssuedUnlockToken;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class VaultServiceImpl implements VaultService {

    private final VaultConfigRepository configRepository;
    private final VaultCredentialRepository credentialRepository;
    private final UserRepository userRepository;
    private final VaultCryptoService cryptoService;
    private final VaultUnlockSessionManager unlockSessionManager;
    private final VaultProperties vaultProperties;
    private final ApplicationEventPublisher eventPublisher;

    public VaultServiceImpl(
            VaultConfigRepository configRepository,
            VaultCredentialRepository credentialRepository,
            UserRepository userRepository,
            VaultCryptoService cryptoService,
            VaultUnlockSessionManager unlockSessionManager,
            VaultProperties vaultProperties,
            ApplicationEventPublisher eventPublisher
    ) {
        this.configRepository = configRepository;
        this.credentialRepository = credentialRepository;
        this.userRepository = userRepository;
        this.cryptoService = cryptoService;
        this.unlockSessionManager = unlockSessionManager;
        this.vaultProperties = vaultProperties;
        this.eventPublisher = eventPublisher;
    }

    @Override
    @Transactional(readOnly = true)
    public VaultStatusResponse getStatus(Long userId, Long authSessionId, String unlockToken) {
        VaultConfig config = configRepository.findByUserId(userId).orElse(null);
        if (config == null) {
            return new VaultStatusResponse(false, false, false, null, null, 0, 0, vaultProperties.getUnlockTtlMinutes());
        }

        Instant now = Instant.now();
        boolean lockedOut = config.isCurrentlyLocked(now);
        boolean unlocked = !lockedOut && unlockSessionManager.isUnlocked(unlockToken, userId, authSessionId);
        Instant expiresAt = unlocked ? unlockSessionManager.getExpiresAt(unlockToken) : null;

        List<VaultCredential> creds = credentialRepository.findByOwnerIdOrderByServiceNameAscUpdatedAtDesc(userId);
        long reusedCount = countReusedPasswords(creds);

        return new VaultStatusResponse(
                true, unlocked, lockedOut, lockedOut ? config.getLockedUntil() : null,
                expiresAt, creds.size(), reusedCount, vaultProperties.getUnlockTtlMinutes()
        );
    }

    @Override
    @Transactional
    public VaultUnlockResponse setupVault(Long userId, Long authSessionId, VaultSetupRequest request, String ipAddress) {
        if (configRepository.existsByUserId(userId)) {
            throw new ConflictException("Password Vault is already configured for this account.");
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("Authentication required."));

        byte[] salt = cryptoService.generateSalt();
        byte[] dek = cryptoService.generateDek();
        char[] masterChars = request.masterPassword().toCharArray();
        byte[] kek = null;

        try {
            int memKb = vaultProperties.getKdfMemoryKb();
            int iter = vaultProperties.getKdfIterations();
            int par = vaultProperties.getKdfParallelism();
            kek = cryptoService.deriveKek(masterChars, salt, memKb, iter, par);

            EncryptedField wrappedDek = cryptoService.encryptBytes(kek, dek, cryptoService.dekAad(userId));

            VaultConfig config = new VaultConfig();
            config.setUser(user);
            config.setKdfSalt(cryptoService.encodeBase64(salt));
            config.setKdfMemoryKb(memKb);
            config.setKdfIterations(iter);
            config.setKdfParallelism(par);
            config.setWrappedDekCiphertext(wrappedDek.ciphertextBase64());
            config.setWrappedDekNonce(wrappedDek.nonceBase64());
            configRepository.save(config);

            IssuedUnlockToken issued = unlockSessionManager.create(userId, authSessionId, dek);

            eventPublisher.publishEvent(new AuditDomainEvent(
                    userId, AuditAction.VAULT_SETUP, "VaultConfig", String.valueOf(config.getId()),
                    ipAddress, "Password vault configured with Argon2id + AES-256-GCM"
            ));
            return new VaultUnlockResponse(true, issued.rawToken(), issued.expiresAt(), "Password Vault created and unlocked.");
        } finally {
            VaultCryptoService.wipe(masterChars);
            VaultCryptoService.wipe(kek);
            VaultCryptoService.wipe(dek);
        }
    }

    @Override
    @Transactional(noRollbackFor = {UnauthorizedException.class, AppException.class})
    public VaultUnlockResponse unlockVault(Long userId, Long authSessionId, VaultUnlockRequest request, String ipAddress) {
        byte[] dek = unwrapDekWithMasterPassword(userId, request.masterPassword(), ipAddress);
        try {
            IssuedUnlockToken issued = unlockSessionManager.create(userId, authSessionId, dek);
            eventPublisher.publishEvent(new AuditDomainEvent(
                    userId, AuditAction.VAULT_UNLOCKED, "VaultConfig", null, ipAddress, "Vault unlocked"
            ));
            return new VaultUnlockResponse(true, issued.rawToken(), issued.expiresAt(), "Vault unlocked.");
        } finally {
            VaultCryptoService.wipe(dek);
        }
    }

    @Override
    public void lockVault(Long userId, Long authSessionId, String unlockToken, String ipAddress) {
        if (unlockToken != null && !unlockToken.isBlank()) {
            unlockSessionManager.lockToken(unlockToken, userId);
        } else {
            unlockSessionManager.lockForSession(userId, authSessionId);
        }
        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.VAULT_LOCKED, "VaultConfig", null, ipAddress, "Vault locked"
        ));
    }

    @Override
    @Transactional(readOnly = true)
    public List<VaultCredentialSummary> listCredentials(Long userId, String query) {
        List<VaultCredential> all = credentialRepository.findByOwnerIdOrderByServiceNameAscUpdatedAtDesc(userId);
        Map<String, Long> fpCounts = fingerprintCounts(all);
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);

        return all.stream()
                .filter(c -> q.isEmpty()
                        || c.getServiceName().toLowerCase(Locale.ROOT).contains(q)
                        || (c.getAppName() != null && c.getAppName().toLowerCase(Locale.ROOT).contains(q))
                        || c.getCategory().name().toLowerCase(Locale.ROOT).contains(q))
                .map(c -> VaultCredentialSummary.from(c, fpCounts.getOrDefault(c.getPasswordFingerprint(), 0L) > 1))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public VaultCredentialSummary getCredentialSummary(Long userId, Long credentialId, String ipAddress) {
        VaultCredential cred = findOwnedCredentialOrAudit(userId, credentialId, ipAddress);
        boolean reused = credentialRepository.countByOwnerIdAndPasswordFingerprint(userId, cred.getPasswordFingerprint()) > 1;
        return VaultCredentialSummary.from(cred, reused);
    }

    @Override
    @Transactional
    public VaultCredentialSummary createCredential(
            Long userId, Long authSessionId, String unlockToken, VaultCredentialSaveRequest request, String ipAddress
    ) {
        byte[] dek = resolveDekForWrite(userId, authSessionId, unlockToken, request.masterPassword(), ipAddress);
        try {
            User owner = userRepository.findById(userId)
                    .orElseThrow(() -> new UnauthorizedException("Authentication required."));

            String serviceName = request.serviceName().trim();
            String normalizedUsername = normalizeOptional(request.username());
            String usernameFp = cryptoService.hmacFingerprint(dek, normalizedUsername, true);

            if (credentialRepository.existsByOwnerIdAndServiceNameIgnoreCaseAndUsernameFingerprint(
                    userId, serviceName, usernameFp
            )) {
                throw new ConflictException("A credential for this service and username already exists in your vault.");
            }

            VaultCredential cred = new VaultCredential();
            cred.setOwner(owner);
            applyEncryptedFields(cred, userId, dek, request, serviceName, normalizedUsername, usernameFp);
            cred = credentialRepository.save(cred);

            boolean reused = credentialRepository.countByOwnerIdAndPasswordFingerprint(userId, cred.getPasswordFingerprint()) > 1;

            eventPublisher.publishEvent(new AuditDomainEvent(
                    userId, AuditAction.VAULT_CREDENTIAL_CREATED, "VaultCredential",
                    String.valueOf(cred.getId()), ipAddress, "Encrypted credential created"
            ));
            return VaultCredentialSummary.from(cred, reused);
        } finally {
            VaultCryptoService.wipe(dek);
        }
    }

    @Override
    @Transactional
    public VaultCredentialSummary updateCredential(
            Long userId, Long authSessionId, String unlockToken, Long credentialId,
            VaultCredentialSaveRequest request, String ipAddress
    ) {
        VaultCredential cred = findOwnedCredentialOrAudit(userId, credentialId, ipAddress);
        byte[] dek = resolveDekForWrite(userId, authSessionId, unlockToken, request.masterPassword(), ipAddress);
        try {
            String serviceName = request.serviceName().trim();
            String normalizedUsername = normalizeOptional(request.username());
            String usernameFp = cryptoService.hmacFingerprint(dek, normalizedUsername, true);

            if (credentialRepository.existsByOwnerIdAndServiceNameIgnoreCaseAndUsernameFingerprintAndIdNot(
                    userId, serviceName, usernameFp, credentialId
            )) {
                throw new ConflictException("Another credential for this service and username already exists.");
            }

            applyEncryptedFields(cred, userId, dek, request, serviceName, normalizedUsername, usernameFp);
            cred = credentialRepository.save(cred);

            boolean reused = credentialRepository.countByOwnerIdAndPasswordFingerprint(userId, cred.getPasswordFingerprint()) > 1;

            eventPublisher.publishEvent(new AuditDomainEvent(
                    userId, AuditAction.VAULT_CREDENTIAL_UPDATED, "VaultCredential",
                    String.valueOf(cred.getId()), ipAddress, "Encrypted credential updated"
            ));
            return VaultCredentialSummary.from(cred, reused);
        } finally {
            VaultCryptoService.wipe(dek);
        }
    }

    @Override
    @Transactional
    public void deleteCredential(Long userId, Long credentialId, String ipAddress) {
        VaultCredential cred = findOwnedCredentialOrAudit(userId, credentialId, ipAddress);
        credentialRepository.delete(cred);
        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.VAULT_CREDENTIAL_DELETED, "VaultCredential",
                String.valueOf(credentialId), ipAddress, "Credential deleted"
        ));
    }

    @Override
    @Transactional(noRollbackFor = {UnauthorizedException.class, AppException.class})
    public VaultCredentialDecrypted revealCredential(
            Long userId, Long credentialId, VaultRevealRequest request, String ipAddress
    ) {
        // Strict ownership check FIRST, then explicit master-password re-authentication
        VaultCredential cred = findOwnedCredentialOrAudit(userId, credentialId, ipAddress);
        byte[] dek = unwrapDekWithMasterPassword(userId, request.masterPassword(), ipAddress);
        try {
            String username = cryptoService.decryptString(
                    dek, cred.getUsernameCiphertext(), cred.getUsernameNonce(), cryptoService.fieldAad(userId, "username"));
            String email = cryptoService.decryptString(
                    dek, cred.getEmailCiphertext(), cred.getEmailNonce(), cryptoService.fieldAad(userId, "email"));
            String url = cryptoService.decryptString(
                    dek, cred.getUrlCiphertext(), cred.getUrlNonce(), cryptoService.fieldAad(userId, "url"));
            String password = cryptoService.decryptString(
                    dek, cred.getPasswordCiphertext(), cred.getPasswordNonce(), cryptoService.fieldAad(userId, "password"));
            String notes = cryptoService.decryptString(
                    dek, cred.getNotesCiphertext(), cred.getNotesNonce(), cryptoService.fieldAad(userId, "notes"));

            eventPublisher.publishEvent(new AuditDomainEvent(
                    userId, AuditAction.VAULT_CREDENTIAL_REVEALED, "VaultCredential",
                    String.valueOf(cred.getId()), ipAddress, "Credential revealed after re-authentication"
            ));
            return new VaultCredentialDecrypted(
                    cred.getId(), cred.getServiceName(), cred.getAppName(), cred.getCategory(),
                    username, email, url, password, notes,
                    cred.getPasswordStrength(), cred.getCreatedAt(), cred.getUpdatedAt()
            );
        } catch (GeneralSecurityException e) {
            throw new AppException("Vault integrity check failed. Data could not be decrypted.", HttpStatus.INTERNAL_SERVER_ERROR);
        } finally {
            VaultCryptoService.wipe(dek);
        }
    }

    private byte[] resolveDekForWrite(
            Long userId, Long authSessionId, String unlockToken, String masterPasswordFallback, String ipAddress
    ) {
        if (masterPasswordFallback != null && !masterPasswordFallback.isBlank()) {
            return unwrapDekWithMasterPassword(userId, masterPasswordFallback, ipAddress);
        }
        return unlockSessionManager.getDekCopy(unlockToken, userId, authSessionId)
                .orElseThrow(() -> new AppException("Vault is locked. Please unlock with your master password.", HttpStatus.LOCKED));
    }

    private byte[] unwrapDekWithMasterPassword(Long userId, String masterPassword, String ipAddress) {
        VaultConfig config = configRepository.findByUserId(userId)
                .orElseThrow(() -> new AppException("Password Vault is not set up yet.", HttpStatus.BAD_REQUEST));

        Instant now = Instant.now();
        if (config.isCurrentlyLocked(now)) {
            eventPublisher.publishEvent(new AuditDomainEvent(
                    userId, AuditAction.VAULT_UNLOCK_FAILED, "VaultConfig",
                    String.valueOf(config.getId()), ipAddress, "Vault locked due to repeated failures"
            ));
            throw new AppException("Vault is temporarily locked due to too many failed attempts. Please try again later.", HttpStatus.LOCKED);
        }

        char[] masterChars = masterPassword.toCharArray();
        byte[] salt = cryptoService.decodeBase64(config.getKdfSalt());
        byte[] kek = null;
        try {
            kek = cryptoService.deriveKek(
                    masterChars, salt, config.getKdfMemoryKb(), config.getKdfIterations(), config.getKdfParallelism()
            );
            byte[] dek = cryptoService.decryptBytes(
                    kek, config.getWrappedDekCiphertext(), config.getWrappedDekNonce(), cryptoService.dekAad(userId)
            );
            if (config.getFailedUnlockCount() > 0 || config.getLockedUntil() != null) {
                config.setFailedUnlockCount(0);
                config.setLockedUntil(null);
                configRepository.save(config);
            }
            return dek;
        } catch (GeneralSecurityException e) {
            int failures = config.getFailedUnlockCount() + 1;
            config.setFailedUnlockCount(failures);
            if (failures >= vaultProperties.getMaxFailedUnlocks()) {
                config.setLockedUntil(now.plus(Duration.ofMinutes(vaultProperties.getLockoutMinutes())));
                eventPublisher.publishEvent(new AuditDomainEvent(
                        userId, AuditAction.VAULT_ACCOUNT_LOCKED, "VaultConfig",
                        String.valueOf(config.getId()), ipAddress, "Max failed vault unlocks reached"
                ));
            } else {
                eventPublisher.publishEvent(new AuditDomainEvent(
                        userId, AuditAction.VAULT_UNLOCK_FAILED, "VaultConfig",
                        String.valueOf(config.getId()), ipAddress, "Invalid master password"
                ));
            }
            configRepository.save(config);
            throw new UnauthorizedException("Invalid master password.");
        } finally {
            VaultCryptoService.wipe(masterChars);
            VaultCryptoService.wipe(kek);
        }
    }

    private void applyEncryptedFields(
            VaultCredential cred, Long userId, byte[] dek, VaultCredentialSaveRequest req,
            String serviceName, String username, String usernameFp
    ) {
        cred.setServiceName(serviceName);
        cred.setAppName(normalizeOptional(req.appName()));
        cred.setCategory(req.category() != null ? req.category() : VaultCategory.GENERAL);
        cred.setUsernameFingerprint(usernameFp);

        if (username != null) {
            EncryptedField ef = cryptoService.encryptString(dek, username, cryptoService.fieldAad(userId, "username"));
            cred.setUsernameCiphertext(ef.ciphertextBase64());
            cred.setUsernameNonce(ef.nonceBase64());
        } else {
            cred.setUsernameCiphertext(null);
            cred.setUsernameNonce(null);
        }

        String email = normalizeOptional(req.email());
        if (email != null) {
            EncryptedField ef = cryptoService.encryptString(dek, email, cryptoService.fieldAad(userId, "email"));
            cred.setEmailCiphertext(ef.ciphertextBase64());
            cred.setEmailNonce(ef.nonceBase64());
        } else {
            cred.setEmailCiphertext(null);
            cred.setEmailNonce(null);
        }

        String url = normalizeOptional(req.url());
        if (url != null) {
            EncryptedField ef = cryptoService.encryptString(dek, url, cryptoService.fieldAad(userId, "url"));
            cred.setUrlCiphertext(ef.ciphertextBase64());
            cred.setUrlNonce(ef.nonceBase64());
        } else {
            cred.setUrlCiphertext(null);
            cred.setUrlNonce(null);
        }

        EncryptedField pwdEf = cryptoService.encryptString(dek, req.password(), cryptoService.fieldAad(userId, "password"));
        cred.setPasswordCiphertext(pwdEf.ciphertextBase64());
        cred.setPasswordNonce(pwdEf.nonceBase64());
        cred.setPasswordFingerprint(cryptoService.hmacFingerprint(dek, req.password(), false));
        cred.setPasswordStrength(cryptoService.calculateStrengthScore(req.password()));

        String notes = normalizeOptional(req.notes());
        if (notes != null) {
            EncryptedField ef = cryptoService.encryptString(dek, notes, cryptoService.fieldAad(userId, "notes"));
            cred.setNotesCiphertext(ef.ciphertextBase64());
            cred.setNotesNonce(ef.nonceBase64());
        } else {
            cred.setNotesCiphertext(null);
            cred.setNotesNonce(null);
        }
    }

    private VaultCredential findOwnedCredentialOrAudit(Long userId, Long credentialId, String ipAddress) {
        return credentialRepository.findByIdAndOwnerId(credentialId, userId)
                .orElseThrow(() -> {
                    eventPublisher.publishEvent(new AuditDomainEvent(
                            userId, AuditAction.UNAUTHORIZED_ACCESS_ATTEMPT, "VaultCredential",
                            String.valueOf(credentialId), ipAddress, "Credential not found or not owned by caller"
                    ));
                    return new ResourceNotFoundException("Credential not found.");
                });
    }

    private static Map<String, Long> fingerprintCounts(List<VaultCredential> creds) {
        Map<String, Long> counts = new HashMap<>();
        for (VaultCredential c : creds) {
            counts.merge(c.getPasswordFingerprint(), 1L, Long::sum);
        }
        return counts;
    }

    private static long countReusedPasswords(List<VaultCredential> creds) {
        return fingerprintCounts(creds).values().stream().filter(cnt -> cnt > 1).count();
    }

    private static String normalizeOptional(String v) {
        if (v == null || v.isBlank()) return null;
        return v.trim();
    }
}
