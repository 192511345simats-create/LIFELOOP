-- ============================================================================
-- LIFELOOP Phase 2 Schema: Authentication, Sessions, Tokens, Audit & Isolation
-- Compatible with MySQL 8.0 and H2 (MySQL mode) for integration testing.
-- ============================================================================

CREATE TABLE users (
    id                  BIGINT AUTO_INCREMENT PRIMARY KEY,
    full_name           VARCHAR(120) NOT NULL,
    email               VARCHAR(180) NOT NULL,
    mobile_number       VARCHAR(25)  NULL,
    password_hash       VARCHAR(255) NOT NULL,
    role                VARCHAR(30)  NOT NULL DEFAULT 'ROLE_USER',
    preferred_language  VARCHAR(20)  NOT NULL DEFAULT 'en',
    timezone            VARCHAR(60)  NOT NULL DEFAULT 'Asia/Kolkata',
    email_verified      BOOLEAN      NOT NULL DEFAULT FALSE,
    enabled             BOOLEAN      NOT NULL DEFAULT TRUE,
    failed_login_count  INT          NOT NULL DEFAULT 0,
    locked_until        TIMESTAMP    NULL,
    created_at          TIMESTAMP    NOT NULL,
    updated_at          TIMESTAMP    NOT NULL,
    CONSTRAINT uk_users_email UNIQUE (email)
);

CREATE TABLE user_sessions (
    id                  BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id             BIGINT       NOT NULL,
    token_hash          VARCHAR(64)  NOT NULL,
    user_agent          VARCHAR(255) NULL,
    ip_address          VARCHAR(64)  NULL,
    remember_me         BOOLEAN      NOT NULL DEFAULT FALSE,
    revoked             BOOLEAN      NOT NULL DEFAULT FALSE,
    expires_at          TIMESTAMP    NOT NULL,
    last_active_at      TIMESTAMP    NOT NULL,
    created_at          TIMESTAMP    NOT NULL,
    updated_at          TIMESTAMP    NOT NULL,
    CONSTRAINT uk_sessions_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_sessions_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);
CREATE INDEX idx_sessions_user_id ON user_sessions (user_id);
CREATE INDEX idx_sessions_expires_at ON user_sessions (expires_at);

CREATE TABLE email_verification_tokens (
    id                  BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id             BIGINT       NOT NULL,
    token_hash          VARCHAR(64)  NOT NULL,
    used                BOOLEAN      NOT NULL DEFAULT FALSE,
    expires_at          TIMESTAMP    NOT NULL,
    created_at          TIMESTAMP    NOT NULL,
    updated_at          TIMESTAMP    NOT NULL,
    CONSTRAINT uk_email_verif_hash UNIQUE (token_hash),
    CONSTRAINT fk_email_verif_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);
CREATE INDEX idx_email_verif_user_id ON email_verification_tokens (user_id);

CREATE TABLE password_reset_tokens (
    id                  BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id             BIGINT       NOT NULL,
    token_hash          VARCHAR(64)  NOT NULL,
    used                BOOLEAN      NOT NULL DEFAULT FALSE,
    expires_at          TIMESTAMP    NOT NULL,
    created_at          TIMESTAMP    NOT NULL,
    updated_at          TIMESTAMP    NOT NULL,
    CONSTRAINT uk_pwd_reset_hash UNIQUE (token_hash),
    CONSTRAINT fk_pwd_reset_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);
CREATE INDEX idx_pwd_reset_user_id ON password_reset_tokens (user_id);

CREATE TABLE audit_logs (
    id                  BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id             BIGINT       NULL,
    action              VARCHAR(60)  NOT NULL,
    resource_type       VARCHAR(60)  NULL,
    resource_id         VARCHAR(64)  NULL,
    ip_address          VARCHAR(64)  NULL,
    details             VARCHAR(500) NULL,
    created_at          TIMESTAMP    NOT NULL,
    CONSTRAINT fk_audit_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE SET NULL
);
CREATE INDEX idx_audit_user_id ON audit_logs (user_id);
CREATE INDEX idx_audit_action ON audit_logs (action);

CREATE TABLE memory_notes (
    id                  BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_id            BIGINT       NOT NULL,
    title               VARCHAR(200) NOT NULL,
    content             TEXT         NOT NULL,
    category            VARCHAR(40)  NOT NULL DEFAULT 'GENERAL',
    pinned              BOOLEAN      NOT NULL DEFAULT FALSE,
    archived            BOOLEAN      NOT NULL DEFAULT FALSE,
    deleted             BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at          TIMESTAMP    NOT NULL,
    updated_at          TIMESTAMP    NOT NULL,
    CONSTRAINT fk_notes_owner FOREIGN KEY (owner_id) REFERENCES users (id) ON DELETE CASCADE
);
CREATE INDEX idx_notes_owner_id ON memory_notes (owner_id);
