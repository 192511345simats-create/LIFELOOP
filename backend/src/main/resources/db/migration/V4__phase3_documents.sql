-- ============================================================================
-- LIFELOOP Phase 3 Task 4: Secure Document Management System
-- Compatible with MySQL 8.0 and H2 (MySQL mode) for integration testing.
-- Does NOT modify V1, V2, or V3. File contents and OCR text are AES-256-GCM encrypted.
-- ============================================================================

CREATE TABLE documents (
    id                      BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_id                BIGINT        NOT NULL,
    display_name            VARCHAR(200)  NOT NULL,
    original_filename       VARCHAR(255)  NOT NULL,
    category                VARCHAR(40)   NOT NULL,
    mime_type               VARCHAR(100)  NOT NULL,
    file_extension          VARCHAR(16)   NOT NULL,
    file_size_bytes         BIGINT        NOT NULL,
    storage_relative_path   VARCHAR(255)  NOT NULL,
    content_sha256          VARCHAR(64)   NOT NULL,
    wrapped_dek_ciphertext  VARCHAR(255)  NOT NULL,
    wrapped_dek_nonce       VARCHAR(64)   NOT NULL,
    content_nonce           VARCHAR(64)   NOT NULL,
    expiry_date             DATE          NULL,
    description             VARCHAR(500)  NULL,
    ocr_status              VARCHAR(30)   NOT NULL DEFAULT 'PENDING',
    ocr_text_ciphertext     LONGTEXT      NULL,
    ocr_text_nonce          VARCHAR(64)   NULL,
    archived                BOOLEAN       NOT NULL DEFAULT FALSE,
    deleted                 BOOLEAN       NOT NULL DEFAULT FALSE,
    created_at              TIMESTAMP     NOT NULL,
    updated_at              TIMESTAMP     NOT NULL,
    CONSTRAINT uk_doc_storage_path UNIQUE (storage_relative_path),
    CONSTRAINT fk_doc_owner FOREIGN KEY (owner_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE INDEX idx_doc_owner_deleted ON documents (owner_id, deleted);
CREATE INDEX idx_doc_owner_category ON documents (owner_id, category);
CREATE INDEX idx_doc_owner_expiry ON documents (owner_id, expiry_date);
