-- ============================================================================
-- LIFELOOP Phase 3 Task 3: Money Management Module
-- Compatible with MySQL 8.0 and H2 (MySQL mode) for integration testing.
-- Does NOT modify V1 or V2. Uses DECIMAL(19,2) for all monetary values.
-- ============================================================================

CREATE TABLE financial_categories (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_id        BIGINT       NULL,
    name            VARCHAR(80)  NOT NULL,
    category_type   VARCHAR(20)  NOT NULL,
    built_in        BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMP    NOT NULL,
    updated_at      TIMESTAMP    NOT NULL,
    CONSTRAINT fk_fin_cat_owner FOREIGN KEY (owner_id) REFERENCES users (id) ON DELETE CASCADE
);
CREATE INDEX idx_fin_cat_owner ON financial_categories (owner_id);
CREATE INDEX idx_fin_cat_type ON financial_categories (category_type);

-- Seed standard built-in income & expense categories (shared read-only templates)
INSERT INTO financial_categories (owner_id, name, category_type, built_in, created_at, updated_at) VALUES
    (NULL, 'Salary', 'INCOME', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (NULL, 'Freelance', 'INCOME', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (NULL, 'Other Income', 'INCOME', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (NULL, 'Food', 'EXPENSE', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (NULL, 'Travel', 'EXPENSE', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (NULL, 'Shopping', 'EXPENSE', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (NULL, 'Bills', 'EXPENSE', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (NULL, 'Education', 'EXPENSE', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (NULL, 'Medical', 'EXPENSE', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (NULL, 'Household', 'EXPENSE', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);

CREATE TABLE financial_records (
    id                       BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_id                 BIGINT         NOT NULL,
    record_type              VARCHAR(20)    NOT NULL,
    person_name              VARCHAR(120)   NULL,
    amount                   DECIMAL(19, 2) NOT NULL,
    repaid_amount            DECIMAL(19, 2) NOT NULL DEFAULT 0.00,
    currency                 VARCHAR(10)    NOT NULL DEFAULT 'INR',
    transaction_date         DATE           NOT NULL,
    expected_repayment_date  DATE           NULL,
    category_id              BIGINT         NULL,
    description              VARCHAR(255)   NULL,
    notes                    TEXT           NULL,
    payment_method           VARCHAR(40)    NULL,
    status                   VARCHAR(25)    NOT NULL,
    deleted                  BOOLEAN        NOT NULL DEFAULT FALSE,
    created_at               TIMESTAMP      NOT NULL,
    updated_at               TIMESTAMP      NOT NULL,
    CONSTRAINT fk_fin_rec_owner FOREIGN KEY (owner_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_fin_rec_category FOREIGN KEY (category_id) REFERENCES financial_categories (id) ON DELETE SET NULL
);
CREATE INDEX idx_fin_rec_owner_type_date ON financial_records (owner_id, record_type, transaction_date);
CREATE INDEX idx_fin_rec_owner_status ON financial_records (owner_id, status);
CREATE INDEX idx_fin_rec_owner_person ON financial_records (owner_id, person_name);

CREATE TABLE repayments (
    id                   BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_id             BIGINT         NOT NULL,
    financial_record_id  BIGINT         NOT NULL,
    amount               DECIMAL(19, 2) NOT NULL,
    repayment_date       DATE           NOT NULL,
    payment_method       VARCHAR(40)    NULL,
    notes                TEXT           NULL,
    idempotency_key      VARCHAR(64)    NULL,
    created_at           TIMESTAMP      NOT NULL,
    updated_at           TIMESTAMP      NOT NULL,
    CONSTRAINT fk_repay_owner FOREIGN KEY (owner_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_repay_record FOREIGN KEY (financial_record_id) REFERENCES financial_records (id) ON DELETE CASCADE,
    CONSTRAINT uk_repay_record_idemp UNIQUE (financial_record_id, idempotency_key)
);
CREATE INDEX idx_repay_record_date ON repayments (financial_record_id, repayment_date);
CREATE INDEX idx_repay_owner ON repayments (owner_id);
