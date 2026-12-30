-- ============================================================================
-- LIFELOOP Phase 3 Task 2: Secure Password Vault (Envelope Encryption)
-- Compatible with MySQL 8.0 and H2 (MySQL mode) for integration testing.
-- Does NOT modify V1. Never stores plaintext master password or credentials.
-- ============================================================================

CREATE TABLE vault_configs (
    id                      BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id                 BIGINT       NOT NULL,
    kdf_salt                VARCHAR(64)  NOT NULL,
    kdf_memory_kb           INT          NOT NULL,
    kdf_iterations          INT          NOT NULL,
    kdf_parallelism         INT          NOT NULL,
    wrapped_dek_ciphertext  VARCHAR(255) NOT NULL,
    wrapped_dek_nonce       VARCHAR(64)  NOT NULL,
    failed_unlock_count     INT          NOT NULL DEFAULT 0,
    locked_until            TIMESTAMP    NULL,
    created_at              TIMESTAMP    NOT NULL,
    updated_at              TIMESTAMP    NOT NULL,
    CONSTRAINT uk_vault_configs_user UNIQUE (user_id),
    CONSTRAINT fk_vault_configs_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE TABLE vault_credentials (
    id                      BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_id                BIGINT       NOT NULL,
    service_name            VARCHAR(150) NOT NULL,
    app_name                VARCHAR(150) NULL,
    category                VARCHAR(40)  NOT NULL DEFAULT 'GENERAL',
    username_ciphertext     TEXT         NULL,
    username_nonce          VARCHAR(64)  NULL,
    email_ciphertext        TEXT         NULL,
    email_nonce             VARCHAR(64)  NULL,
    url_ciphertext          TEXT         NULL,
    url_nonce               VARCHAR(64)  NULL,
    password_ciphertext     TEXT         NOT NULL,
    password_nonce          VARCHAR(64)  NOT NULL,
    notes_ciphertext        TEXT         NULL,
    notes_nonce             VARCHAR(64)  NULL,
    username_fingerprint    VARCHAR(64)  NULL,
    password_fingerprint    VARCHAR(64)  NOT NULL,
    password_strength       INT          NOT NULL,
    created_at              TIMESTAMP    NOT NULL,
    updated_at              TIMESTAMP    NOT NULL,
    CONSTRAINT fk_vault_cred_owner FOREIGN KEY (owner_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT uk_vault_owner_service_user UNIQUE (owner_id, service_name, username_fingerprint)
);

CREATE INDEX idx_vault_cred_owner ON vault_credentials (owner_id);
CREATE INDEX idx_vault_cred_owner_pwd_fp ON vault_credentials (owner_id, password_fingerprint);
