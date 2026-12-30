# Software Requirements Specification (SRS)
## LIFELOOP — Intelligent AI-Powered Personal and Household Life Management System

**Document Standard:** IEEE 830 / ISO/IEC/IEEE 29148 Style  
**Application Version:** `0.2.0`  
**Status:** Phase 7 Finalisation (Grounded in Verified Implemented Codebase)

---

## 1. Introduction

### 1.1 Purpose
This Software Requirements Specification (SRS) defines the functional, non-functional, interface, database, and security requirements of **LIFELOOP**, a personal and household life-management web application with encrypted digital memory, persistent recurring reminders, family collaboration, and a hybrid conversational AI companion.

### 1.2 Scope
LIFELOOP enables individuals and households to manage:
- Personal notes (**My Memory**)
- Encrypted credentials (**Secure Password Vault**)
- Encrypted documents with OCR metadata extraction (**Secure Documents**)
- Personal lending, borrowing, repayments, income, and expenses (**Money Management**)
- Birthdays, anniversaries, and milestones (**Important Days**)
- Persistent recurring reminders and follow-ups (**Smart Reminder Engine**)
- Household appliances, warranties, repairs, bills, and subscriptions (**Household Management**)
- Role-based household sharing and task assignment (**Family Collaboration**)
- Natural-language assistance and voice interaction (**AI Companion & "Hey LIFELOOP"**)

### 1.3 Definitions and Abbreviations

| Term | Definition |
|---|---|
| **AAD** | Additional Authenticated Data bound to AES-256-GCM ciphertext |
| **AES-256-GCM** | Authenticated Encryption with Associated Data using 256-bit keys and 12-byte random nonces |
| **Argon2id** | Memory-hard password hashing and key derivation function (RFC 9106) |
| **CSRF** | Cross-Site Request Forgery (`CookieCsrfTokenRepository` + `X-XSRF-TOKEN`) |
| **DEK / KEK** | Data Encryption Key / Key Encryption Key |
| **IDOR** | Insecure Direct Object Reference |
| **OCR** | Optical Character Recognition (Tesseract OCR + Poppler PDF tools) |
| **PWA** | Progressive Web Application (`manifest.webmanifest`, `sw.js`, `offline.html`) |
| **RBAC** | Role-Based Access Control (`OWNER`, `ADMIN`, `MEMBER`) |
| **STT / TTS** | Speech-to-Text / Text-to-Speech (Browser Web Speech API) |
| **VAPID** | Voluntary Application Server Identification (RFC 8292) for Web Push (RFC 8291) |

---

## 2. Overall Description

### 2.1 Product Perspective
LIFELOOP is a client-server web application composed of:
1. **Frontend SPA/PWA:** React 18 + Vite + Tailwind CSS served as static assets (`frontend/dist/`), communicating with `/api/*` via cookie-authenticated JSON and multipart REST requests.
2. **Backend REST & Scheduler Service:** Java 21 + Spring Boot 3.4.2 exposing 12 REST controllers (`@RestController`) and a persistent `@Scheduled` reminder engine.
3. **Relational Database:** MySQL 8.0 managed via Flyway migrations (`V1`–`V8`).
4. **Encrypted File Store:** Local private directory (`STORAGE_ROOT`, outside public web root) holding `.enc` document payloads.
5. **Local AI & OCR Adapters:** Provider-independent `AiProviderClient` (`OllamaProviderClient` or `local` fallback) and `TesseractOcrService` (gracefully degrades when binaries are absent).

### 2.2 User Classes
- **Standard Authenticated User:** Owns private Notes, Password Vault, Documents, Money records, Important Days, Reminders, and personal Household records.
- **Household Owner (`OWNER`):** Creates/updates/deletes a household, invites `ADMIN` or `MEMBER` users, changes member roles, removes members, and shares resources.
- **Household Administrator (`ADMIN`):** Invites `MEMBER` users, revokes invitations, removes `MEMBER` users, and manages shared reminders.
- **Household Member (`MEMBER`):** Views explicitly shared household assets, repairs, bills/tasks, and shared reminders; can leave the household at any time.
- **Unauthenticated Visitor:** Restricted to `/login`, `/register`, `GET /api/health`, `GET /api/auth/csrf`, and public auth endpoints; all other `/api/**` routes return `401 Unauthorized`.

### 2.3 Operating Environment
- **Server:** JVM 21, MySQL 8.0+, persistent filesystem for `STORAGE_ROOT`, optional Ollama/Tesseract/Poppler binaries.
- **Client:** Modern desktop and mobile browsers (Chrome/Edge recommended for PWA install, Web Push, and Web Speech API).

---

## 3. Functional Requirements

### 3.1 Authentication & User Management (`FR-AUTH`)
- **FR-AUTH-1:** Users shall register with full name, email, optional mobile number, and password (`AuthController` `POST /api/auth/register`), hashed via `Argon2PasswordEncoder`.
- **FR-AUTH-2:** Users shall sign in (`POST /api/auth/login`) with email, password, and optional `rememberMe` (`24h` standard / `30d` remember-me `HttpOnly` `LIFELOOP_SESSION` cookie).
- **FR-AUTH-3:** The system shall enforce login attempt protection (`max-failed-logins: 5`, `lockout-minutes: 15`) and allow users to list/revoke active sessions and change passwords.
- **FR-AUTH-4 *(Partially Implemented)*:** Token generation and endpoints for email verification (`/verify-email`) and password reset (`/forgot-password`, `/reset-password`) are implemented; outbound SMTP email delivery, Google OAuth2, and MFA are **not** implemented.

### 3.2 My Memory (`FR-MEM`)
- **FR-MEM-1:** Users shall create, read, update, delete, archive, pin, categorize (`NoteCategory`), and search personal notes (`/api/notes`).
- **FR-MEM-2:** Private notes (`NoteCategory.PRIVATE`) shall be masked in ordinary AI assistant search summaries.

### 3.3 Secure Password Vault (`FR-VAULT`)
- **FR-VAULT-1:** Users shall configure a separate master password (`POST /api/vault/setup`) using Argon2id + `VAULT_MASTER_PEPPER`.
- **FR-VAULT-2:** Unlocking (`POST /api/vault/unlock`) shall issue a short-lived `X-Vault-Token` (`5` minutes TTL) and lock automatically on expiration or explicit `POST /api/vault/lock`.
- **FR-VAULT-3:** All credential fields shall be encrypted with AES-256-GCM; ordinary list endpoints shall mask secrets, and revealing a password shall require `/credentials/{id}/reveal`.
- **FR-VAULT-4:** Vault credentials shall never be exposed in AI assistant responses or notifications.

### 3.4 Secure Document Management & OCR (`FR-DOC`)
- **FR-DOC-1:** Users shall upload PDF, JPG, JPEG, and PNG files up to `10 MB` (`POST /api/documents`), validated by extension, MIME type, and file header.
- **FR-DOC-2:** Uploaded bytes shall be encrypted using envelope AES-256-GCM (`DocumentCryptoService`) and stored outside the public web root (`STORAGE_ROOT`).
- **FR-DOC-3:** When Tesseract OCR and Poppler are available, the system shall extract text and structured metadata (dates, amounts, expiry dates) safely without failing uploads if OCR binaries are missing.
- **FR-DOC-4:** Users shall preview, download, edit metadata, delete, and explicitly query their own documents (`POST /api/documents/{id}/ask`).

### 3.5 Money Management (`FR-MONEY`)
- **FR-MONEY-1:** Users shall record `LENT`, `BORROWED`, `INCOME`, `EXPENSE`, `DEPOSIT`, and `REFUND` transactions (`/api/money/records`) using `BigDecimal` (`DECIMAL(19,2)`).
- **FR-MONEY-2:** Users shall record partial or full repayments (`POST /api/money/records/{id}/repayments`) while preserving full repayment history and preventing negative amounts or over-repayment.
- **FR-MONEY-3:** Users shall manage custom categories and view real-time outstanding balances (`GET /api/money/summary`).

### 3.6 Important Days (`FR-EVENT`)
- **FR-EVENT-1:** Users shall create, edit, delete, and list important days (`/api/important-days`) supporting birthdays, anniversaries, exams, meetings, functions, and custom events with `NONE` or `YEARLY` recurrence and custom reminder offsets.

### 3.7 Smart Recurring Reminder Engine & Notifications (`FR-REM`)
- **FR-REM-1:** Users shall create, edit, pause, resume (idempotently), and delete reminders (`/api/reminders`) supporting `ONCE`, `DAILY`, `WEEKLY`, `MONTHLY`, `YEARLY`, and `CUSTOM` intervals in timezone `Asia/Kolkata` (default).
- **FR-REM-2:** Each scheduled trigger shall generate an independent `ReminderOccurrence` (`PENDING`, `SENT`, `COMPLETED`, `SNOOZED`, `MISSED`); completing an occurrence shall never delete the recurring rule.
- **FR-REM-3:** `ReminderSchedulerService` shall poll MySQL every `60s`, perform startup missed-reminder recovery, respect quiet hours (`NotificationPreference`), and dispatch via `InAppNotificationChannel` and `WebPushNotificationChannel` (`NotificationService`).
- **FR-REM-4 *(Partially Verified)*:** Browser Web Push uses RFC 8291 AES-128-GCM payload encryption and RFC 8292 VAPID JWTs; closed-browser delivery through live browser push services requires an HTTPS deployment and remains unverified in production HTTPS.

### 3.8 AI Companion, Multilingual Support & Voice (`FR-AI`)
- **FR-AI-1:** `CompositeAssistantStrategy` shall process typed and voice-transcribed messages via `POST /api/assistant/message`.
- **FR-AI-2:** `LocalRuleAssistantStrategy` shall run first for security guardrails, intent extraction (English, Tamil script, and common Tanglish patterns), multi-turn slot filling, and confirmation drafts (`POST /api/assistant/confirm` required before persisting records).
- **FR-AI-3:** `PersonalMemorySearchService` shall retrieve authorized records across modules and support numbered `SEARCH_CLARIFICATION` selection.
- **FR-AI-4:** When `AI_PROVIDER=ollama`, `OllamaProviderClient` shall provide grounded phrasing and open-ended conversation, falling back to local rules if unavailable.
- **FR-AI-5:** Browser voice input (STT), spoken responses (TTS), and `"Hey LIFELOOP"` wake-word detection shall operate only while the web app tab is active and microphone permission is granted.

### 3.9 Household Management & Family Collaboration (`FR-HH`, `FR-FAM`)
- **FR-HH-1:** Users shall manage household assets/appliances, link their own encrypted invoice/warranty documents, schedule warranty expiry reminders via `ReminderService`, log repair/service history, and track bills/subscriptions/tasks with `BigDecimal` summaries (`/api/household/**`).
- **FR-FAM-1:** Users shall create households (`/api/family/households`), invite members via SHA-256 hashed one-time tokens, accept/reject/revoke invitations, and enforce `OWNER`/`ADMIN`/`MEMBER` RBAC.
- **FR-FAM-2:** Sharing assets, bills/tasks, or reminders with a household shall be **explicit** (`sharedWithHousehold = true` or `shareReminder`); private Notes, Password Vault, Money records, and linked Documents shall never be shared automatically.
- **FR-FAM-3:** Removing or leaving a member shall immediately revoke shared access, clear task assignments, and remove their shared reminders, recording an `AuditLog` entry.

---

## 4. Non-Functional Requirements

- **NFR-1 (Usability & Responsiveness):** Responsive desktop (`≥1024px`), tablet, and mobile (`390×844`) layouts verified with zero horizontal overflow on `/household` and `/family`.
- **NFR-2 (Reliability & Persistence):** All user data, schedules, occurrences, and audit logs persist in MySQL 8.0 (`hibernate.ddl-auto=validate`, Flyway `V1`–`V8`).
- **NFR-3 (Performance):** HikariCP pool (`max 10`, `min-idle 2`); `open-in-view=false`; static-only Service Worker caching (`sw.js`).
- **NFR-4 (Maintainability & OOAD):** Layered Spring Boot architecture applying Strategy (`AssistantStrategy`), Composite (`CompositeAssistantStrategy`), Observer (`AuditDomainEvent` + `AuditEventListener`), Channel abstraction (`NotificationChannel`), and Repository patterns.
- **NFR-5 (Zero-Budget Compatibility):** All core features operate without paid APIs or licenses.

---

## 5. External Interface Requirements

- **User Interface:** React 18 SPA with 14 routes (`/`, `/login`, `/register`, `/assistant`, `/memory`, `/documents`, `/vault`, `/money`, `/important-days`, `/reminders`, `/household`, `/family`, `/settings`), collapsible sidebar, topbar voice/notifications/profile menu, and PWA install/update banner.
- **API Interface:** JSON over HTTP/HTTPS under `/api/**` (plus `multipart/form-data` for `/api/documents`), returning standardized `ApiErrorResponse` (`status`, `message`, `fieldErrors`, `timestamp`) via `GlobalExceptionHandler`.
- **External Processes:** Local Ollama HTTP API (`/api/generate` / `/api/chat`), Tesseract CLI, Poppler `pdftotext`/`pdftoppm`, and standard Web Push endpoints over HTTPS.

---

## 6. Database Requirements

- **Engine:** MySQL 8.0 (`utf8mb4`), schema managed exclusively by Flyway `V1`–`V8` (**25 application tables**, plus `flyway_schema_history`):
  - Auth & Audit: `users`, `user_sessions`, `email_verification_tokens`, `password_reset_tokens`, `audit_logs`
  - Personal Memory & Vault: `memory_notes`, `vault_configs`, `vault_credentials`
  - Finance & Docs: `financial_categories`, `financial_records`, `repayments`, `documents`
  - Events & Reminders: `important_days`, `reminders`, `reminder_occurrences`, `notifications`, `push_subscriptions`, `notification_preferences`
  - Household & Family: `households`, `household_members`, `household_invitations`, `household_assets`, `household_repairs`, `household_items`, `household_shared_reminders`
- **Integrity:** Foreign keys (`ON DELETE CASCADE` / `SET NULL`), unique constraints (e.g., `uk_hm_household_user`, `uk_hi_token_hash`), `CHECK` constraints for non-negative financial/asset amounts, and `DECIMAL(19,2)` precision.

---

## 7. Security Requirements

- **SEC-1:** Passwords and Vault master passwords hashed/derived with Argon2id (`19456 KB`, `2` iterations).
- **SEC-2:** Session tokens and family invitation tokens stored as SHA-256 hashes; raw tokens never persisted or returned in list/detail APIs.
- **SEC-3:** Strict ownership (`owner_id`) and household membership checks on every controller/service; unauthorized resource lookups return `404` or `403` and emit `UNAUTHORIZED_ACCESS_ATTEMPT` audit events.
- **SEC-4:** CSRF protection (`X-XSRF-TOKEN`) on all mutating authenticated requests; strict CORS origin allowlist; `server.error.include-message=never`.
- **SEC-5:** Private documents and Password Vault secrets are never exposed in logs, Service Worker caches, notifications, or household shared views.

---

## 8. Constraints and Assumptions

- Closed-browser Web Push and browser microphone access require a secure **HTTPS** origin in production.
- In-memory rate limiting, vault unlock sessions, and AI conversation context assume a single backend JVM instance.
- Local Ollama (`llama3.2:1b`) and Tesseract/Poppler depend on host binary availability; if unavailable, LIFELOOP degrades to deterministic local AI rules and non-OCR encrypted document storage.

---

## 9. Acceptance Criteria

1. All 8 Flyway migrations validate and apply cleanly on MySQL 8.0 (`hibernate.ddl-auto=validate`).
2. Automated backend test suite passes with zero failures (`69 / 69` passing in `mvn package -B`).
3. Frontend production bundle builds cleanly (`npm run build`).
4. Real browser E2E verification confirms auth, CRUD persistence across reloads, family invitations/roles, household sharing, strict cross-user privacy isolation, mobile responsiveness, and zero console/HTTP errors (`23 / 23` passing).
