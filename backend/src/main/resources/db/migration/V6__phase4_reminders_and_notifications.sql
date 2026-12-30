-- ============================================================================
-- LIFELOOP Phase 4 Task 2: Smart Recurring Reminder Engine & Notifications
-- Compatible with MySQL 8.0 and H2 (MySQL mode) for integration testing.
-- Does NOT modify V1, V2, V3, V4, or V5.
-- ============================================================================

CREATE TABLE reminders (
    id                          BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_id                    BIGINT        NOT NULL,
    title                       VARCHAR(180)  NOT NULL,
    message                     VARCHAR(1000) NULL,
    category                    VARCHAR(40)   NOT NULL DEFAULT 'GENERAL',
    linked_important_day_id     BIGINT        NULL,
    recurrence_type             VARCHAR(20)   NOT NULL DEFAULT 'ONCE',
    recurrence_interval         INT           NOT NULL DEFAULT 1,
    start_date                  DATE          NOT NULL,
    end_date                    DATE          NULL,
    due_time                    TIME          NOT NULL DEFAULT '09:00:00',
    timezone                    VARCHAR(64)   NOT NULL DEFAULT 'Asia/Kolkata',
    status                      VARCHAR(20)   NOT NULL DEFAULT 'ACTIVE',
    follow_up_enabled           BOOLEAN       NOT NULL DEFAULT TRUE,
    follow_up_interval_minutes  INT           NOT NULL DEFAULT 60,
    max_follow_up_attempts      INT           NOT NULL DEFAULT 3,
    last_scheduled_date         DATE          NULL,
    next_due_at                 TIMESTAMP     NULL,
    deleted                     BOOLEAN       NOT NULL DEFAULT FALSE,
    created_at                  TIMESTAMP     NOT NULL,
    updated_at                  TIMESTAMP     NOT NULL,
    CONSTRAINT fk_reminders_owner FOREIGN KEY (owner_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_reminders_important_day FOREIGN KEY (linked_important_day_id) REFERENCES important_days (id) ON DELETE SET NULL,
    CONSTRAINT chk_reminders_interval CHECK (recurrence_interval >= 1),
    CONSTRAINT chk_reminders_follow_up_interval CHECK (follow_up_interval_minutes >= 5),
    CONSTRAINT chk_reminders_follow_up_attempts CHECK (max_follow_up_attempts >= 0)
);

CREATE INDEX idx_reminders_owner_deleted ON reminders (owner_id, deleted);
CREATE INDEX idx_reminders_owner_status ON reminders (owner_id, status);
CREATE INDEX idx_reminders_due_scan ON reminders (status, deleted, next_due_at);

CREATE TABLE reminder_occurrences (
    id                BIGINT AUTO_INCREMENT PRIMARY KEY,
    reminder_id       BIGINT       NOT NULL,
    owner_id          BIGINT       NOT NULL,
    scheduled_date    DATE         NOT NULL,
    scheduled_for     TIMESTAMP    NOT NULL,
    effective_due_at  TIMESTAMP    NOT NULL,
    status            VARCHAR(20)  NOT NULL DEFAULT 'PENDING',
    follow_up_count   INT          NOT NULL DEFAULT 0,
    next_follow_up_at TIMESTAMP    NULL,
    last_notified_at  TIMESTAMP    NULL,
    completed_at      TIMESTAMP    NULL,
    snoozed_until     TIMESTAMP    NULL,
    notes             VARCHAR(500) NULL,
    version           BIGINT       NOT NULL DEFAULT 0,
    created_at        TIMESTAMP    NOT NULL,
    updated_at        TIMESTAMP    NOT NULL,
    CONSTRAINT fk_occurrences_reminder FOREIGN KEY (reminder_id) REFERENCES reminders (id) ON DELETE CASCADE,
    CONSTRAINT fk_occurrences_owner FOREIGN KEY (owner_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT uk_occurrence_reminder_date UNIQUE (reminder_id, scheduled_date)
);

CREATE INDEX idx_occurrences_owner_status_due ON reminder_occurrences (owner_id, status, effective_due_at);
CREATE INDEX idx_occurrences_due_scan ON reminder_occurrences (status, effective_due_at);
CREATE INDEX idx_occurrences_followup_scan ON reminder_occurrences (status, next_follow_up_at);

CREATE TABLE notifications (
    id               BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_id         BIGINT        NOT NULL,
    reminder_id      BIGINT        NULL,
    occurrence_id    BIGINT        NULL,
    title            VARCHAR(180)  NOT NULL,
    body             VARCHAR(1000) NOT NULL,
    type             VARCHAR(30)   NOT NULL,
    channel          VARCHAR(20)   NOT NULL,
    delivery_status  VARCHAR(20)   NOT NULL,
    delivery_error   VARCHAR(500)  NULL,
    dedupe_key       VARCHAR(160)  NOT NULL,
    is_read          BOOLEAN       NOT NULL DEFAULT FALSE,
    delivered_at     TIMESTAMP     NULL,
    read_at          TIMESTAMP     NULL,
    created_at       TIMESTAMP     NOT NULL,
    updated_at       TIMESTAMP     NOT NULL,
    CONSTRAINT fk_notifications_owner FOREIGN KEY (owner_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_notifications_reminder FOREIGN KEY (reminder_id) REFERENCES reminders (id) ON DELETE SET NULL,
    CONSTRAINT fk_notifications_occurrence FOREIGN KEY (occurrence_id) REFERENCES reminder_occurrences (id) ON DELETE SET NULL,
    CONSTRAINT uk_notifications_dedupe_key UNIQUE (dedupe_key)
);

CREATE INDEX idx_notifications_owner_unread ON notifications (owner_id, is_read, created_at);
CREATE INDEX idx_notifications_owner_created ON notifications (owner_id, created_at);

CREATE TABLE push_subscriptions (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_id       BIGINT       NOT NULL,
    endpoint       VARCHAR(600) NOT NULL,
    endpoint_hash  VARCHAR(64)  NOT NULL,
    p256dh_key     VARCHAR(255) NOT NULL,
    auth_key       VARCHAR(255) NOT NULL,
    user_agent     VARCHAR(300) NULL,
    active         BOOLEAN      NOT NULL DEFAULT TRUE,
    failure_count  INT          NOT NULL DEFAULT 0,
    last_error     VARCHAR(500) NULL,
    created_at     TIMESTAMP    NOT NULL,
    updated_at     TIMESTAMP    NOT NULL,
    CONSTRAINT fk_push_subs_owner FOREIGN KEY (owner_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT uk_push_subs_owner_hash UNIQUE (owner_id, endpoint_hash)
);

CREATE INDEX idx_push_subs_owner_active ON push_subscriptions (owner_id, active);
