-- ============================================================================
-- LIFELOOP — Dedicated Database & Least-Privilege Application User (MySQL 8.0)
-- Target instance: MySQL80 on 127.0.0.1:3307
-- Does NOT modify or delete any existing databases or users.
--
-- Replace <STRONG_RANDOM_PASSWORD> before running, or run scripts/setup-db.ps1
-- which generates a cryptographic password automatically and stores it in .env.
-- ============================================================================

CREATE DATABASE IF NOT EXISTS lifeloop
  CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

CREATE USER IF NOT EXISTS 'lifeloop_app'@'localhost'
  IDENTIFIED BY '<STRONG_RANDOM_PASSWORD>';

CREATE USER IF NOT EXISTS 'lifeloop_app'@'127.0.0.1'
  IDENTIFIED BY '<STRONG_RANDOM_PASSWORD>';

-- Least-privilege grants scoped ONLY to the `lifeloop` database.
-- No access to other databases, no SUPER, FILE, GRANT OPTION, or DROP DATABASE.
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES, DROP
  ON lifeloop.* TO 'lifeloop_app'@'localhost';

GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES, DROP
  ON lifeloop.* TO 'lifeloop_app'@'127.0.0.1';

FLUSH PRIVILEGES;
