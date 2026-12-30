-- ============================================================================
-- LIFELOOP Phase 6 Task 2: Household Management & Family Collaboration
-- Compatible with MySQL 8.0 and H2 (MySQL mode) for integration testing.
-- Does NOT modify V1–V7.
-- ============================================================================

CREATE TABLE households (
    id          BIGINT        AUTO_INCREMENT PRIMARY KEY,
    name        VARCHAR(140)  NOT NULL,
    description VARCHAR(500)  NULL,
    owner_id    BIGINT        NOT NULL,
    currency    VARCHAR(8)    NOT NULL DEFAULT 'INR',
    deleted     BOOLEAN       NOT NULL DEFAULT FALSE,
    created_at  TIMESTAMP     NOT NULL,
    updated_at  TIMESTAMP     NOT NULL,
    CONSTRAINT fk_households_owner FOREIGN KEY (owner_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE INDEX idx_households_owner ON households (owner_id, deleted);

CREATE TABLE household_members (
    id           BIGINT      AUTO_INCREMENT PRIMARY KEY,
    household_id BIGINT      NOT NULL,
    user_id      BIGINT      NOT NULL,
    role         VARCHAR(20) NOT NULL DEFAULT 'MEMBER',
    joined_at    TIMESTAMP   NOT NULL,
    created_at   TIMESTAMP   NOT NULL,
    updated_at   TIMESTAMP   NOT NULL,
    CONSTRAINT fk_hm_household FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_hm_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT uk_hm_household_user UNIQUE (household_id, user_id)
);

CREATE INDEX idx_hm_user ON household_members (user_id);

CREATE TABLE household_invitations (
    id            BIGINT       AUTO_INCREMENT PRIMARY KEY,
    household_id  BIGINT       NOT NULL,
    invited_by_id BIGINT       NOT NULL,
    invited_email VARCHAR(180) NOT NULL,
    role          VARCHAR(20)  NOT NULL DEFAULT 'MEMBER',
    token_hash    VARCHAR(64)  NOT NULL,
    status        VARCHAR(20)  NOT NULL DEFAULT 'PENDING',
    expires_at    TIMESTAMP    NOT NULL,
    responded_at  TIMESTAMP    NULL,
    created_at    TIMESTAMP    NOT NULL,
    updated_at    TIMESTAMP    NOT NULL,
    CONSTRAINT fk_hi_household FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_hi_inviter FOREIGN KEY (invited_by_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT uk_hi_token_hash UNIQUE (token_hash)
);

CREATE INDEX idx_hi_email_status ON household_invitations (invited_email, status);
CREATE INDEX idx_hi_household_status ON household_invitations (household_id, status);

CREATE TABLE household_assets (
    id                    BIGINT         AUTO_INCREMENT PRIMARY KEY,
    owner_id              BIGINT         NOT NULL,
    household_id          BIGINT         NULL,
    name                  VARCHAR(180)   NOT NULL,
    category              VARCHAR(30)    NOT NULL DEFAULT 'APPLIANCE',
    brand                 VARCHAR(120)   NULL,
    model                 VARCHAR(120)   NULL,
    serial_number         VARCHAR(120)   NULL,
    purchase_date         DATE           NULL,
    purchase_price        DECIMAL(19, 2) NULL,
    warranty_expiry_date  DATE           NULL,
    seller                VARCHAR(160)   NULL,
    notes                 VARCHAR(1000)  NULL,
    invoice_document_id   BIGINT         NULL,
    warranty_document_id  BIGINT         NULL,
    warranty_reminder_id  BIGINT         NULL,
    shared_with_household BOOLEAN        NOT NULL DEFAULT FALSE,
    deleted               BOOLEAN        NOT NULL DEFAULT FALSE,
    created_at            TIMESTAMP      NOT NULL,
    updated_at            TIMESTAMP      NOT NULL,
    CONSTRAINT fk_ha_owner FOREIGN KEY (owner_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_ha_household FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE SET NULL,
    CONSTRAINT fk_ha_invoice_doc FOREIGN KEY (invoice_document_id) REFERENCES documents (id) ON DELETE SET NULL,
    CONSTRAINT fk_ha_warranty_doc FOREIGN KEY (warranty_document_id) REFERENCES documents (id) ON DELETE SET NULL,
    CONSTRAINT fk_ha_warranty_rem FOREIGN KEY (warranty_reminder_id) REFERENCES reminders (id) ON DELETE SET NULL,
    CONSTRAINT chk_ha_price_nonneg CHECK (purchase_price IS NULL OR purchase_price >= 0)
);

CREATE INDEX idx_ha_owner ON household_assets (owner_id, deleted);
CREATE INDEX idx_ha_household_shared ON household_assets (household_id, shared_with_household, deleted);
CREATE INDEX idx_ha_warranty ON household_assets (warranty_expiry_date);

CREATE TABLE household_repairs (
    id               BIGINT         AUTO_INCREMENT PRIMARY KEY,
    asset_id         BIGINT         NOT NULL,
    owner_id         BIGINT         NOT NULL,
    title            VARCHAR(180)   NOT NULL,
    description      VARCHAR(1000)  NULL,
    service_date     DATE           NOT NULL,
    cost             DECIMAL(19, 2) NULL,
    service_provider VARCHAR(160)   NULL,
    status           VARCHAR(20)    NOT NULL DEFAULT 'PENDING',
    next_service_date DATE          NULL,
    created_at       TIMESTAMP      NOT NULL,
    updated_at       TIMESTAMP      NOT NULL,
    CONSTRAINT fk_hr_asset FOREIGN KEY (asset_id) REFERENCES household_assets (id) ON DELETE CASCADE,
    CONSTRAINT fk_hr_owner FOREIGN KEY (owner_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT chk_hr_cost_nonneg CHECK (cost IS NULL OR cost >= 0)
);

CREATE INDEX idx_hr_asset ON household_repairs (asset_id, service_date);
CREATE INDEX idx_hr_status ON household_repairs (status);

CREATE TABLE household_items (
    id                    BIGINT         AUTO_INCREMENT PRIMARY KEY,
    owner_id              BIGINT         NOT NULL,
    household_id          BIGINT         NULL,
    assigned_to_user_id   BIGINT         NULL,
    item_type             VARCHAR(25)    NOT NULL DEFAULT 'TASK',
    title                 VARCHAR(180)   NOT NULL,
    description           VARCHAR(1000)  NULL,
    amount                DECIMAL(19, 2) NULL,
    due_date              DATE           NULL,
    recurrence_type       VARCHAR(20)    NOT NULL DEFAULT 'ONCE',
    status                VARCHAR(20)    NOT NULL DEFAULT 'PENDING',
    linked_reminder_id    BIGINT         NULL,
    shared_with_household BOOLEAN        NOT NULL DEFAULT FALSE,
    deleted               BOOLEAN        NOT NULL DEFAULT FALSE,
    created_at            TIMESTAMP      NOT NULL,
    updated_at            TIMESTAMP      NOT NULL,
    CONSTRAINT fk_hitem_owner FOREIGN KEY (owner_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_hitem_household FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE SET NULL,
    CONSTRAINT fk_hitem_assignee FOREIGN KEY (assigned_to_user_id) REFERENCES users (id) ON DELETE SET NULL,
    CONSTRAINT fk_hitem_reminder FOREIGN KEY (linked_reminder_id) REFERENCES reminders (id) ON DELETE SET NULL,
    CONSTRAINT chk_hitem_amount_nonneg CHECK (amount IS NULL OR amount >= 0)
);

CREATE INDEX idx_hitem_owner ON household_items (owner_id, deleted);
CREATE INDEX idx_hitem_household_shared ON household_items (household_id, shared_with_household, deleted);
CREATE INDEX idx_hitem_assignee ON household_items (assigned_to_user_id, status);

CREATE TABLE household_shared_reminders (
    id                  BIGINT    AUTO_INCREMENT PRIMARY KEY,
    household_id        BIGINT    NOT NULL,
    reminder_id         BIGINT    NOT NULL,
    shared_by_id        BIGINT    NOT NULL,
    assigned_to_user_id BIGINT    NULL,
    created_at          TIMESTAMP NOT NULL,
    updated_at          TIMESTAMP NOT NULL,
    CONSTRAINT fk_hsr_household FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_hsr_reminder FOREIGN KEY (reminder_id) REFERENCES reminders (id) ON DELETE CASCADE,
    CONSTRAINT fk_hsr_shared_by FOREIGN KEY (shared_by_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_hsr_assignee FOREIGN KEY (assigned_to_user_id) REFERENCES users (id) ON DELETE SET NULL,
    CONSTRAINT uk_hsr_household_reminder UNIQUE (household_id, reminder_id)
);

CREATE INDEX idx_hsr_household ON household_shared_reminders (household_id);
