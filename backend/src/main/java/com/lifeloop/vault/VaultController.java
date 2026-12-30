package com.lifeloop.vault;

import com.lifeloop.security.SecurityUtils;
import com.lifeloop.security.UserPrincipal;
import com.lifeloop.vault.VaultDtos.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/vault")
public class VaultController {

    public static final String VAULT_TOKEN_HEADER = "X-Vault-Token";

    private final VaultService vaultService;

    public VaultController(VaultService vaultService) {
        this.vaultService = vaultService;
    }

    @GetMapping("/status")
    public ResponseEntity<VaultStatusResponse> status(
            @RequestHeader(value = VAULT_TOKEN_HEADER, required = false) String unlockToken
    ) {
        UserPrincipal principal = SecurityUtils.requireCurrentUser();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(vaultService.getStatus(principal.getId(), principal.getSessionId(), unlockToken));
    }

    @PostMapping("/setup")
    public ResponseEntity<VaultUnlockResponse> setup(
            @Valid @RequestBody VaultSetupRequest request,
            HttpServletRequest httpRequest
    ) {
        UserPrincipal principal = SecurityUtils.requireCurrentUser();
        VaultUnlockResponse res = vaultService.setupVault(
                principal.getId(), principal.getSessionId(), request, httpRequest.getRemoteAddr()
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(res);
    }

    @PostMapping("/unlock")
    public ResponseEntity<VaultUnlockResponse> unlock(
            @Valid @RequestBody VaultUnlockRequest request,
            HttpServletRequest httpRequest
    ) {
        UserPrincipal principal = SecurityUtils.requireCurrentUser();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(vaultService.unlockVault(
                        principal.getId(), principal.getSessionId(), request, httpRequest.getRemoteAddr()
                ));
    }

    @PostMapping("/lock")
    public ResponseEntity<Map<String, String>> lock(
            @RequestHeader(value = VAULT_TOKEN_HEADER, required = false) String unlockToken,
            HttpServletRequest httpRequest
    ) {
        UserPrincipal principal = SecurityUtils.requireCurrentUser();
        vaultService.lockVault(principal.getId(), principal.getSessionId(), unlockToken, httpRequest.getRemoteAddr());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Map.of("message", "Password Vault locked."));
    }

    /**
     * Metadata-only list/search endpoint. NEVER exposes decrypted secrets.
     */
    @GetMapping("/credentials")
    public ResponseEntity<List<VaultCredentialSummary>> listCredentials(
            @RequestParam(value = "q", required = false) String query
    ) {
        Long userId = SecurityUtils.requireCurrentUserId();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(vaultService.listCredentials(userId, query));
    }

    @GetMapping("/credentials/{credentialId}")
    public ResponseEntity<VaultCredentialSummary> getCredentialSummary(
            @PathVariable Long credentialId,
            HttpServletRequest httpRequest
    ) {
        Long userId = SecurityUtils.requireCurrentUserId();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(vaultService.getCredentialSummary(userId, credentialId, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/credentials")
    public ResponseEntity<VaultCredentialSummary> createCredential(
            @RequestHeader(value = VAULT_TOKEN_HEADER, required = false) String unlockToken,
            @Valid @RequestBody VaultCredentialSaveRequest request,
            HttpServletRequest httpRequest
    ) {
        UserPrincipal principal = SecurityUtils.requireCurrentUser();
        VaultCredentialSummary created = vaultService.createCredential(
                principal.getId(), principal.getSessionId(), unlockToken, request, httpRequest.getRemoteAddr()
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(created);
    }

    @PutMapping("/credentials/{credentialId}")
    public ResponseEntity<VaultCredentialSummary> updateCredential(
            @PathVariable Long credentialId,
            @RequestHeader(value = VAULT_TOKEN_HEADER, required = false) String unlockToken,
            @Valid @RequestBody VaultCredentialSaveRequest request,
            HttpServletRequest httpRequest
    ) {
        UserPrincipal principal = SecurityUtils.requireCurrentUser();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(vaultService.updateCredential(
                        principal.getId(), principal.getSessionId(), unlockToken,
                        credentialId, request, httpRequest.getRemoteAddr()
                ));
    }

    @DeleteMapping("/credentials/{credentialId}")
    public ResponseEntity<Void> deleteCredential(
            @PathVariable Long credentialId,
            HttpServletRequest httpRequest
    ) {
        Long userId = SecurityUtils.requireCurrentUserId();
        vaultService.deleteCredential(userId, credentialId, httpRequest.getRemoteAddr());
        return ResponseEntity.noContent().build();
    }

    /**
     * Explicit master-password re-authentication required before revealing or copying any secret.
     */
    @PostMapping("/credentials/{credentialId}/reveal")
    public ResponseEntity<VaultCredentialDecrypted> revealCredential(
            @PathVariable Long credentialId,
            @Valid @RequestBody VaultRevealRequest request,
            HttpServletRequest httpRequest
    ) {
        Long userId = SecurityUtils.requireCurrentUserId();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(vaultService.revealCredential(userId, credentialId, request, httpRequest.getRemoteAddr()));
    }
}
