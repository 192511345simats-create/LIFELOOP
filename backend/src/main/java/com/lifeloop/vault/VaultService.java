package com.lifeloop.vault;

import com.lifeloop.vault.VaultDtos.*;
import java.util.List;

public interface VaultService {
    VaultStatusResponse getStatus(Long userId, Long authSessionId, String unlockToken);
    VaultUnlockResponse setupVault(Long userId, Long authSessionId, VaultSetupRequest request, String ipAddress);
    VaultUnlockResponse unlockVault(Long userId, Long authSessionId, VaultUnlockRequest request, String ipAddress);
    void lockVault(Long userId, Long authSessionId, String unlockToken, String ipAddress);
    List<VaultCredentialSummary> listCredentials(Long userId, String query);
    VaultCredentialSummary getCredentialSummary(Long userId, Long credentialId, String ipAddress);
    VaultCredentialSummary createCredential(
            Long userId, Long authSessionId, String unlockToken, VaultCredentialSaveRequest request, String ipAddress
    );
    VaultCredentialSummary updateCredential(
            Long userId, Long authSessionId, String unlockToken, Long credentialId, VaultCredentialSaveRequest request, String ipAddress
    );
    void deleteCredential(Long userId, Long credentialId, String ipAddress);
    VaultCredentialDecrypted revealCredential(
            Long userId, Long credentialId, VaultRevealRequest request, String ipAddress
    );
}
