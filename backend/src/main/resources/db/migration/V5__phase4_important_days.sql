-- ============================================================================
-- LIFELOOP Phase 4 Task 1: Important Days and Events Management
-- Compatible with MySQL 8.0 and H2 (MySQL mode) for integration testing.
-- Does NOT modify V1, V2, V3, or V4.
-- ============================================================================

CREATE TABLE important_days (
    id                    BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_id              BIGINT        NOT NULL,
    title                 VARCHAR(180)  NOT NULL,
    description           VARCHAR(1000) NULL,
    event_date            DATE          NOT NULL,
    event_time            TIME          NULL,
    category              VARCHAR(40)   NOT NULL,
    recurrence_type       VARCHAR(20)   NOT NULL DEFAULT 'NONE',
    reminder_offset_days  INT           NULL,
    deleted               BOOLEAN       NOT NULL DEFAULT FALSE,
    created_at            TIMESTAMP     NOT NULL,
    updated_at            TIMESTAMP     NOT NULL,
    CONSTRAINT fk_important_days_owner FOREIGN KEY (owner_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE INDEX idx_important_days_owner_deleted ON important_days (owner_id, deleted);
CREATE INDEX idx_important_days_owner_date ON important_days (owner_id, event_date);
CREATE INDEX idx_important_days_owner_cat ON important_days (owner_id, category);
