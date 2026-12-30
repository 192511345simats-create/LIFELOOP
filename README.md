# LIFELOOP

> **Remember • Remind • Live Better.**

**Official Project Title:** Design and Development of an Intelligent AI-Powered Personal and Household Life Management System with Secure Digital Memory.

---

## 1. Project Overview

LIFELOOP is a full-stack, zero-budget personal and household life-management platform designed for ordinary users (students, parents, families, working professionals, business owners, and senior citizens). Instead of scattering notes, bills, warranties, personal loans, important dates, reminders, and credentials across disconnected apps, LIFELOOP provides a unified workspace backed by persistent MySQL storage, authenticated encryption, a recurring reminder engine, and a conversational AI assistant with confirmation safeguards.

---

## 2. Problem Statement

Individuals and households routinely lose track of critical everyday responsibilities:
- Informal money lent to or borrowed from friends and family lacks structured repayment tracking.
- Appliance warranties, purchase invoices, and repair histories are buried in paper files or unencrypted folders.
- Recurring bills, birthdays, and servicing dates are forgotten when notifications depend on an open browser tab.
- Reusing or storing passwords in plain notes exposes sensitive credentials.
- Non-technical users struggle with complex productivity tools and prefer natural-language interaction (including English, Tamil, and colloquial Tanglish).

---

## 3. Objectives

1. Provide a clean, responsive, accessible web application with consistent LIFELOOP branding (`Remember • Remind • Live Better.`).
2. Enforce strict per-user data isolation using Argon2id authentication, server-backed `HttpOnly` sessions, and CSRF protection.
3. Protect sensitive records using authenticated **AES-256-GCM** encryption (Password Vault credentials and Secure Documents stored outside the web root).
4. Automate recurring schedules and follow-ups through a persistent MySQL-backed Spring Boot scheduler (`Asia/Kolkata` default).
5. Deliver a hybrid, zero-budget AI companion (`LocalRuleAssistantStrategy` + optional local `Ollama`) that extracts structured intents, searches authorized personal records, and **requires explicit user confirmation** before persisting changes.
6. Enable explicit, role-based Household Management and Family Collaboration without automatically exposing private user records.

---

## 4. Implemented Features and Modules

| Module | Route | Status | Capabilities |
|---|---|---|---|
| **Authentication & Sessions** | `/login`, `/register`, `/settings` | Implemented & Tested | Registration, login, logout, active session management/revocation, password change, Argon2id hashing, rate limiting, login lockout. *(Email verification & password reset token flows exist in DB/API; SMTP email delivery is not wired yet.)* |
| **Home Dashboard** | `/` | Implemented & Tested | Personalized greeting, live date, quick actions, today's reminders, upcoming important days, and AI input bar. |
| **AI Assistant & Voice** | `/assistant`, Topbar Voice | Implemented & Tested | Hybrid conversational assistant (`LocalRuleAssistantStrategy` + optional `Ollama` `llama3.2:1b`), English/Tamil/Tanglish intent extraction, multi-turn slot filling, confirmation before save, context-aware personal search with numbered clarification, Web Speech API STT/TTS, `"Hey LIFELOOP"` wake phrase (active-tab browser support). |
| **My Memory** | `/memory` | Implemented & Tested | Create, edit, delete, archive, pin, categorize, and search personal notes; AI-suggested categorization. |
| **Secure Password Vault** | `/vault` | Implemented & Tested | Separate Argon2id master password (`VAULT_MASTER_PEPPER`), AES-256-GCM per-credential encryption, 5-minute unlock session (`X-Vault-Token`), re-auth reveal, password generator, strength & reuse detection. |
| **Secure Documents & OCR** | `/documents` | Implemented & Tested | Upload PDF/JPG/JPEG/PNG (max 10 MB), envelope AES-256-GCM encryption outside web root, preview/download/metadata/expiry tracking, Tesseract OCR (`eng`) + Poppler (`pdftotext`/`pdftoppm`), explicit `/ask` document Q&A. |
| **Money Management** | `/money` | Implemented & Tested | Lent, borrowed, partial/full repayments, income/expenses, custom categories, exact `BigDecimal` summaries, filters, and AI confirmation flow. |
| **Important Days** | `/important-days` | Implemented & Tested | Birthdays, anniversaries, exams, meetings, custom events, yearly recurrence, custom reminder offsets, upcoming chronological feed. |
| **Smart Recurring Reminders** | `/reminders` | Implemented & Tested | One-time, daily, weekly, monthly, yearly, and custom interval schedules; independent `ReminderOccurrence` states (`PENDING`, `SENT`, `COMPLETED`, `SNOOZED`, `MISSED`); persistent 60s scheduler; startup recovery; snooze, pause, idempotent resume, follow-ups. |
| **Household Management** | `/household` | Implemented & Tested | Asset/appliance inventory, owner-only invoice/warranty doc linking, warranty expiry reminders, repair/maintenance logs, bills/subscriptions/tasks, `BigDecimal` household summaries, search/filter/sort. |
| **Family Collaboration** | `/family` | Implemented & Tested | Create/manage households, SHA-256 hashed one-time invite tokens, pending inbox accept/reject, `OWNER`/`ADMIN`/`MEMBER` RBAC, task assignment, explicit asset/item/reminder sharing, member cleanup, audit trail. |
| **Notifications & PWA** | `/settings`, `sw.js` | Implemented & Partially Verified | In-app notification center, quiet hours & preferences, installable PWA manifest, offline fallback (`offline.html`), RFC 8291/8292 Web Push (`VapidKeyService`, `WebPushCryptoService`). *Verified locally via integration tests and HTTP sink; closed-browser production HTTPS push delivery is not yet verified on a live HTTPS domain.* |

---

## 5. Technology Stack

- **Frontend:** React `18.3.1`, Vite `6.1.0`, React Router `6.29.0`, Tailwind CSS `3.4.17`, Lucide React `0.475.0`, Web Speech API, Service Worker + Web Push API, Playwright (dev E2E).
- **Backend:** Java `21`, Spring Boot `3.4.2` (Web, Security, Data JPA, Validation), Bouncy Castle `1.79` (Argon2id & secp256r1/HKDF Web Push crypto), Flyway (`flyway-core`, `flyway-mysql`).
- **Database:** MySQL Community Edition `8.0` (verified on `8.0.46`, port `3307`), H2 (test profile).
- **AI & OCR (Zero-Budget / Local):** Deterministic multilingual rules + optional local `Ollama` (`llama3.2:1b`), Tesseract OCR (`5.4.0`), Poppler (`pdftotext`, `pdftoppm`).

---

## 6. System Architecture

```text
+-------------------------------------------------------------------+
|               React 18 + Vite PWA (localhost:5173)                |
|  Pages (14 routes) | AuthContext | VoiceAssistant | sw.js (PWA)   |
+---------------------------------+---------------------------------+
                                  | HTTPS / REST JSON (/api/*)
                                  | Cookie: LIFELOOP_SESSION + X-XSRF-TOKEN
                                  v
+-------------------------------------------------------------------+
|             Spring Boot 3.4.2 Backend (localhost:8080)            |
|  SecurityConfig -> RateLimitFilter -> SessionAuthenticationFilter |
|  Controllers (12) -> Services -> Repositories (25) -> Entities(25)|
|  AI (CompositeAssistantStrategy) | ReminderSchedulerService (60s) |
|  VaultCryptoService | DocumentCryptoService | WebPushCryptoService|
+----------+------------------------+-------------------+-----------+
           |                        |                   |
           v                        v                   v
+--------------------+   +--------------------+   +-----------------+
|   MySQL 8.0 DB     |   | Encrypted Storage  |   | Local AI & OCR  |
|  Flyway V1 - V8    |   | ./storage/documents|   | Ollama /        |
|  (25 JPA tables)   |   | (AES-256-GCM .enc) |   | Tesseract+Poppler|
+--------------------+   +--------------------+   +-----------------+
```

### Repository Structure

```text
LIFELOOP/
├── backend/
│   ├── pom.xml
│   └── src/
│       ├── main/java/com/lifeloop/   # 21 packages (ai, audit, config, controller, document, ...)
│       ├── main/resources/
│       │   ├── application.yml
│       │   └── db/migration/         # Flyway V1__*.sql .. V8__*.sql
│       └── test/java/com/lifeloop/   # 23 unit & integration test classes
├── frontend/
│   ├── package.json
│   ├── vite.config.js
│   ├── public/                       # manifest.webmanifest, sw.js, offline.html, SVG/PNG icons
│   └── src/                          # components, context, pages, services, utils
├── docs/                             # SRS.md and OOAD documentation
├── storage/documents/                # Encrypted document blobs (outside web root, gitignored)
├── .env.example                      # Environment template (no secrets committed)
└── README.md
```

---

## 7. Prerequisites

- **Java JDK:** 21 (verified with Eclipse Adoptium `21.0.13`)
- **Apache Maven:** 3.9+ (verified with `3.9.6`)
- **Node.js & npm:** Node 20+ / npm 10+
- **MySQL Community Server:** 8.0+
- **Optional Local Tools:**
  - **Ollama** (`http://localhost:11434`, e.g., `llama3.2:1b`) for local LLM phrasing/chat
  - **Tesseract OCR** & **Poppler** (`pdftotext`, `pdftoppm`) for image and PDF OCR

---

## 8. Installation and Setup

1. **Clone / open the repository** (`LIFELOOP/`).
2. **Configure environment variables:** Copy `.env.example` to `.env` in the repository root and populate strong random values for database credentials and encryption keys (never commit `.env`).
3. **Create the MySQL database & application user:**
   ```sql
   CREATE DATABASE IF NOT EXISTS lifeloop CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
   CREATE USER 'lifeloop_app'@'localhost' IDENTIFIED BY '<strong-password>';
   GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES ON lifeloop.* TO 'lifeloop_app'@'localhost';
   FLUSH PRIVILEGES;
   ```
4. **Install frontend dependencies:**
   ```powershell
   cd frontend
   npm install
   ```

---

## 9. Environment Variables (Names Only)

Defined in [application.yml](file:///C:/Users/jenef/Downloads/LIFELOOP/backend/src/main/resources/application.yml) and [.env.example](file:///C:/Users/jenef/Downloads/LIFELOOP/.env.example):

- **Server & Security:** `SERVER_PORT`, `FRONTEND_ORIGIN`, `SESSION_COOKIE_SECURE`, `EXPOSE_DEV_TOKENS`
- **Database:** `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD`
- **Encryption:** `VAULT_MASTER_PEPPER`, `DOC_ENCRYPTION_KEY` (Base64-encoded 32-byte key), `STORAGE_ROOT`
- **AI Provider:** `AI_PROVIDER` (`local` or `ollama`), `OLLAMA_BASE_URL`, `OLLAMA_MODEL`, `OLLAMA_TIMEOUT_SECONDS`
- **OCR:** `OCR_ENABLED`, `TESSERACT_PATH`, `PDFTOTEXT_PATH`, `PDFTOPPM_PATH`, `OCR_LANGUAGES`, `PDF_MAX_OCR_PAGES`
- **Reminders & Web Push:** `REMINDER_SCHEDULER_ENABLED`, `REMINDER_POLL_MS`, `REMINDER_MISSED_GRACE_HOURS`, `LIFELOOP_VAPID_PUBLIC_KEY`, `LIFELOOP_VAPID_PRIVATE_KEY`, `LIFELOOP_VAPID_SUBJECT`
- **Frontend Build (optional):** `VITE_API_BASE_URL` (defaults to `/api`)

*(Note: `.env.example` lists `VAPID_*` placeholders, while `application.yml` reads `LIFELOOP_VAPID_*`.)*

---

## 10. Database Setup and Migrations

Flyway runs automatically on backend startup (`spring.flyway.enabled=true`, `hibernate.ddl-auto=validate`):

1. `V1__phase2_auth_and_isolation.sql` — Users, sessions, email/password tokens, memory notes, audit logs.
2. `V2__phase3_password_vault.sql` — Vault config and encrypted credentials.
3. `V3__phase3_money_management.sql` — Financial categories, records, and repayments.
4. `V4__phase3_documents.sql` — Encrypted document metadata and OCR fields.
5. `V5__phase4_important_days.sql` — Important days and recurring events.
6. `V6__phase4_reminders_and_notifications.sql` — Reminders, occurrences, notifications, push subscriptions.
7. `V7__phase6_notification_preferences.sql` — Quiet hours and channel preferences.
8. `V8__phase6_household_and_family.sql` — Households, members, invitations, assets, repairs, items, shared reminders.

---

## 11. Running the Application

### Backend (Spring Boot)
```powershell
cd backend
mvn package -B
java -jar target/lifeloop-backend-0.2.0.jar
```
Verify health at `http://localhost:8080/api/health` (`{"status":"UP","service":"lifeloop-backend"}`).

### Frontend (Vite Dev Server / Production Build)
```powershell
cd frontend
npm run dev       # Development server on http://localhost:5173 (proxies /api -> :8080)
npm run build     # Production static bundle in frontend/dist/
```

---

## 12. Testing Instructions

- **Backend Unit & Integration Suite (23 test classes, H2 MySQL-mode + Flyway V1–V8):**
  ```powershell
  cd backend
  mvn test -B
  ```
  *Verified baseline:* **69 tests run, 0 failures, 0 errors, 0 skipped** (`WebPushIntegrationTest` mocks `WebPushTransportClient`).
- **Frontend Production Build Check:**
  ```powershell
  cd frontend
  npm run build
  ```
- **End-to-End Browser Verification:** Executed via Playwright against installed Google Chrome (`channel: 'chrome'`) covering `/register`, `/login`, `/documents`, `/vault`, `/memory`, `/family`, and `/household` (**23 / 23 checks passing**, **0** console/page/HTTP errors).

---

## 13. Current Limitations

- **No SMTP, Google OAuth2, or TOTP MFA:** Email verification and password reset tokens are generated in the database/API, but outbound email delivery, Google sign-in, and MFA are not yet implemented.
- **Web Push HTTPS Requirement:** Web Push encryption and delivery are verified via automated tests and a local HTTP push sink; closed-browser delivery through browser push services (FCM/WNS) requires deploying behind a valid HTTPS origin.
- **Voice Wake Word (`"Hey LIFELOOP"`):** Browser Web Speech API recognition only operates while a supported browser tab is active and microphone permission is granted; closed-browser voice listening is not possible in web browsers.
- **OCR Language Packs:** Host verification covers `eng` / `osd`; non-English document OCR requires installing additional Tesseract `.traineddata` packs.
- **Single-Instance In-Memory State:** Rate limiting (`RateLimitFilter`), vault unlock tokens (`VaultUnlockSessionManager`), and multi-turn AI context (`ConversationContextStore`) are stored in JVM memory.
- **No Automated Email for Family Invites:** Invitations are delivered via the in-app Pending Invitations inbox and a one-time token shown once to the inviter.
