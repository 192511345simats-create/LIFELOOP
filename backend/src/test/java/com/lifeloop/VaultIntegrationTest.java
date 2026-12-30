package com.lifeloop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lifeloop.entity.VaultConfig;
import com.lifeloop.entity.VaultCredential;
import com.lifeloop.repository.VaultConfigRepository;
import com.lifeloop.repository.VaultCredentialRepository;
import com.lifeloop.vault.VaultController;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class VaultIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private VaultConfigRepository configRepository;

    @Autowired
    private VaultCredentialRepository credentialRepository;

    private record SignedInUser(Long id, Cookie cookie) {}

    private SignedInUser registerAndLogin(String prefix) throws Exception {
        String email = prefix + "+" + UUID.randomUUID().toString().substring(0, 8) + "@lifeloop.local";
        String password = "AuthUserPass#2026";

        MvcResult reg = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", prefix + " Vault",
                                "email", email,
                                "password", password
                        ))))
                .andExpect(status().isCreated())
                .andReturn();

        Long userId = objectMapper.readTree(reg.getResponse().getContentAsString()).path("user").path("id").asLong();

        Cookie cookie = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", password,
                                "rememberMe", false
                        ))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie("LIFELOOP_SESSION");

        return new SignedInUser(userId, cookie);
    }

    private String setupVault(Cookie session, String masterPassword) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/vault/setup")
                        .with(csrf())
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("masterPassword", masterPassword))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.unlocked").value(true))
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).path("unlockToken").asText();
    }

    @Test
    void vaultRequiresAuthRejectsWeakMasterAndNeverStoresPlaintextSecrets() throws Exception {
        mockMvc.perform(get("/api/vault/status")).andExpect(status().isUnauthorized());

        SignedInUser alice = registerAndLogin("vault-crypto");
        String master = "MyVeryStrongMaster#2026!";

        // Weak master password rejected
        mockMvc.perform(post("/api/vault/setup")
                        .with(csrf())
                        .cookie(alice.cookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("masterPassword", "short"))))
                .andExpect(status().isBadRequest());

        String unlockToken = setupVault(alice.cookie(), master);

        // Duplicate setup rejected
        mockMvc.perform(post("/api/vault/setup")
                        .with(csrf())
                        .cookie(alice.cookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("masterPassword", master))))
                .andExpect(status().isConflict());

        // VaultConfig never contains plaintext master password
        VaultConfig cfg = configRepository.findByUserId(alice.id()).orElseThrow();
        assertThat(cfg.getWrappedDekCiphertext()).doesNotContain(master);
        assertThat(cfg.getKdfSalt()).isNotBlank();
        assertThat(cfg.getWrappedDekNonce()).isNotBlank();

        String secretPwd = "UltraSecretBank!9876";
        String secretUser = "alice.secret.user";
        String secretUrl = "https://secure-bank.example/login";

        // Save first credential
        MvcResult c1Res = mockMvc.perform(post("/api/vault/credentials")
                        .with(csrf())
                        .cookie(alice.cookie())
                        .header(VaultController.VAULT_TOKEN_HEADER, unlockToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "serviceName", "MyBank",
                                "appName", "MyBank Mobile",
                                "category", "BANKING",
                                "username", secretUser,
                                "email", "alice@bank.example",
                                "url", secretUrl,
                                "password", secretPwd,
                                "notes", "Branch code 42"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.username").doesNotExist())
                .andExpect(jsonPath("$.url").doesNotExist())
                .andReturn();

        long id1 = objectMapper.readTree(c1Res.getResponse().getContentAsString()).path("id").asLong();
        VaultCredential stored1 = credentialRepository.findById(id1).orElseThrow();

        // Real AES-256-GCM encryption: never plaintext, never plain Base64(plaintext)
        String b64PlainPwd = Base64.getEncoder().encodeToString(secretPwd.getBytes(StandardCharsets.UTF_8));
        assertThat(stored1.getPasswordCiphertext()).isNotEqualTo(secretPwd).isNotEqualTo(b64PlainPwd);
        assertThat(stored1.getUsernameCiphertext()).doesNotContain(secretUser);
        assertThat(stored1.getUrlCiphertext()).doesNotContain(secretUrl);
        assertThat(stored1.getPasswordNonce()).isNotEqualTo(stored1.getUsernameNonce());

        // Duplicate (serviceName + username) rejected
        mockMvc.perform(post("/api/vault/credentials")
                        .with(csrf())
                        .cookie(alice.cookie())
                        .header(VaultController.VAULT_TOKEN_HEADER, unlockToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "serviceName", "mybank",
                                "username", secretUser.toUpperCase(),
                                "password", "Different#Pass123"
                        ))))
                .andExpect(status().isConflict());

        // Second credential reusing the exact same password -> unique ciphertext/nonce, reusedPassword=true
        MvcResult c2Res = mockMvc.perform(post("/api/vault/credentials")
                        .with(csrf())
                        .cookie(alice.cookie())
                        .header(VaultController.VAULT_TOKEN_HEADER, unlockToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "serviceName", "ShoppingSite",
                                "category", "SHOPPING",
                                "username", "alice-shop",
                                "password", secretPwd
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reusedPassword").value(true))
                .andReturn();

        long id2 = objectMapper.readTree(c2Res.getResponse().getContentAsString()).path("id").asLong();
        VaultCredential stored2 = credentialRepository.findById(id2).orElseThrow();
        assertThat(stored2.getPasswordCiphertext()).isNotEqualTo(stored1.getPasswordCiphertext());
        assertThat(stored2.getPasswordNonce()).isNotEqualTo(stored1.getPasswordNonce());

        // Ordinary list/search API never exposes decrypted secrets
        MvcResult listRes = mockMvc.perform(get("/api/vault/credentials?q=bank").cookie(alice.cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn();
        assertThat(listRes.getResponse().getContentAsString())
                .doesNotContain(secretPwd)
                .doesNotContain(secretUser)
                .doesNotContain(secretUrl);

        // Reveal with WRONG master password fails
        mockMvc.perform(post("/api/vault/credentials/" + id1 + "/reveal")
                        .with(csrf())
                        .cookie(alice.cookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("masterPassword", "WrongMaster#999"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid master password."));

        // Reveal with CORRECT master password succeeds with exact decrypted fields
        mockMvc.perform(post("/api/vault/credentials/" + id1 + "/reveal")
                        .with(csrf())
                        .cookie(alice.cookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("masterPassword", master))))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.username").value(secretUser))
                .andExpect(jsonPath("$.url").value(secretUrl))
                .andExpect(jsonPath("$.password").value(secretPwd))
                .andExpect(jsonPath("$.notes").value("Branch code 42"));

        // Update credential
        mockMvc.perform(put("/api/vault/credentials/" + id1)
                        .with(csrf())
                        .cookie(alice.cookie())
                        .header(VaultController.VAULT_TOKEN_HEADER, unlockToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "serviceName", "MyBank",
                                "category", "BANKING",
                                "username", secretUser,
                                "password", "RotatedNewPass!2026"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reusedPassword").value(false));

        // Tamper ciphertext in DB -> AES-GCM authentication tag MUST fail
        VaultCredential tampered = credentialRepository.findById(id1).orElseThrow();
        byte[] rawCt = Base64.getDecoder().decode(tampered.getPasswordCiphertext());
        rawCt[0] = (byte) (rawCt[0] ^ 0xFF);
        tampered.setPasswordCiphertext(Base64.getEncoder().encodeToString(rawCt));
        credentialRepository.save(tampered);

        mockMvc.perform(post("/api/vault/credentials/" + id1 + "/reveal")
                        .with(csrf())
                        .cookie(alice.cookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("masterPassword", master))))
                .andExpect(status().isInternalServerError());

        // Lock vault invalidates unlock token immediately
        mockMvc.perform(post("/api/vault/lock")
                        .with(csrf())
                        .cookie(alice.cookie())
                        .header(VaultController.VAULT_TOKEN_HEADER, unlockToken))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/vault/credentials")
                        .with(csrf())
                        .cookie(alice.cookie())
                        .header(VaultController.VAULT_TOKEN_HEADER, unlockToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "serviceName", "AfterLock",
                                "password", "ShouldFail#1234"
                        ))))
                .andExpect(status().isLocked());

        // Delete credential works
        mockMvc.perform(delete("/api/vault/credentials/" + id2)
                        .with(csrf())
                        .cookie(alice.cookie()))
                .andExpect(status().isNoContent());
    }

    @Test
    void vaultEnforcesCrossUserIsolationAndBruteForceLockout() throws Exception {
        SignedInUser alice = registerAndLogin("vault-iso-a");
        SignedInUser bob = registerAndLogin("vault-iso-b");

        String aliceMaster = "AliceMaster#2026!";
        String bobMaster = "BobMaster#2026!";
        String aliceToken = setupVault(alice.cookie(), aliceMaster);
        String bobToken = setupVault(bob.cookie(), bobMaster);

        MvcResult created = mockMvc.perform(post("/api/vault/credentials")
                        .with(csrf())
                        .cookie(alice.cookie())
                        .header(VaultController.VAULT_TOKEN_HEADER, aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "serviceName", "AliceEmail",
                                "username", "alice@mail.local",
                                "password", "AliceSecret#99"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        long aliceCredId = objectMapper.readTree(created.getResponse().getContentAsString()).path("id").asLong();

        // Bob cannot see, reveal, update, or delete Alice's credential
        mockMvc.perform(get("/api/vault/credentials").cookie(bob.cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(get("/api/vault/credentials/" + aliceCredId).cookie(bob.cookie()))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/vault/credentials/" + aliceCredId + "/reveal")
                        .with(csrf())
                        .cookie(bob.cookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("masterPassword", bobMaster))))
                .andExpect(status().isNotFound());

        mockMvc.perform(put("/api/vault/credentials/" + aliceCredId)
                        .with(csrf())
                        .cookie(bob.cookie())
                        .header(VaultController.VAULT_TOKEN_HEADER, bobToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "serviceName", "Hacked",
                                "password", "Nope#1234"
                        ))))
                .andExpect(status().isNotFound());

        mockMvc.perform(delete("/api/vault/credentials/" + aliceCredId)
                        .with(csrf())
                        .cookie(bob.cookie()))
                .andExpect(status().isNotFound());

        // Brute-force lockout on Bob's vault: 5 wrong master passwords -> 423 Locked
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/vault/unlock")
                            .with(csrf())
                            .cookie(bob.cookie())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("masterPassword", "WrongAttempt#" + i))))
                    .andExpect(status().isUnauthorized());
        }

        // Even correct master password is blocked while locked out
        mockMvc.perform(post("/api/vault/unlock")
                        .with(csrf())
                        .cookie(bob.cookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("masterPassword", bobMaster))))
                .andExpect(status().isLocked());

        // Status reflects lockout
        JsonNode bobStatus = objectMapper.readTree(
                mockMvc.perform(get("/api/vault/status").cookie(bob.cookie()))
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString()
        );
        assertThat(bobStatus.path("lockedOut").asBoolean()).isTrue();
    }
}
