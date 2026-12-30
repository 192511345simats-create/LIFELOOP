-- ============================================================================
-- LIFELOOP Phase 6 Task 1: Notification Preferences & Quiet Hours
-- Compatible with MySQL 8.0 and H2 (MySQL mode) for integration testing.
-- Does NOT modify V1–V6.
-- ============================================================================

CREATE TABLE notification_preferences (
    id                        BIGINT       AUTO_INCREMENT PRIMARY KEY,
    user_id                   BIGINT       NOT NULL,
    in_app_enabled            BOOLEAN      NOT NULL DEFAULT TRUE,
    push_enabled              BOOLEAN      NOT NULL DEFAULT TRUE,
    reminder_push_enabled     BOOLEAN      NOT NULL DEFAULT TRUE,
    important_day_push_enabled BOOLEAN     NOT NULL DEFAULT TRUE,
    quiet_hours_enabled       BOOLEAN      NOT NULL DEFAULT FALSE,
    quiet_hours_start         TIME         NOT NULL DEFAULT '22:00:00',
    quiet_hours_end           TIME         NOT NULL DEFAULT '07:00:00',
    timezone                  VARCHAR(64)  NOT NULL DEFAULT 'Asia/Kolkata',
    created_at                TIMESTAMP    NOT NULL,
    updated_at                TIMESTAMP    NOT NULL,
    CONSTRAINT fk_notif_prefs_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT uk_notif_prefs_user UNIQUE (user_id)
);
