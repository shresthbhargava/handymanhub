# HunarSetu Phase 1A (Pilot Backend) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build every backend piece the Phase 1 pilot needs (PIN login, consent, admin onboarding, evidence with verified photo uploads, mentor assignment and assessment, VCI v2 scores, blinded practical tests, pseudonymised export, consent withdrawal, audit log), so that the Phase 1B PWA only has to call it.

**Architecture:** Four new Spring Modulith modules are added beside Phase 0's: `audit`, `evidence`, `assessment`, `scoring` and `pilot`. Each exposes a small API in its root package and keeps its repositories internal. Modules call each other's API classes. The one event, `EvidenceSubmitted`, is handled synchronously inside the submit transaction, so a submission and its mentor assignments commit or fail together. Photos go straight from the phone to S3-compatible storage (Cloudflare R2) through presigned URLs. The server verifies, cleans and hashes them at submit time.

**Tech Stack:** Java 17, Spring Boot 3.3.6, Spring Security, JJWT 0.12.7, Flyway 10, MySQL 8.4 / H2 (MySQL mode), Spring Modulith 1.2.13, AWS SDK for Java v2 `s3` 2.61.7.

**Spec:** `docs/superpowers/specs/2026-12-24-hunarsetu-platform-design.md`, sections 2, 4.1–4.5, 5.4, 6 and 7. Phase 0 is merged (`main` at `d3c8145`).

**Not in this plan (Phase 1B and owner work):**
- The Hindi PWA, its offline outbox, and the mentor and admin screens.
- Moving the access token to 15 minutes. That needs the frontend to refresh tokens, so it ships with 1B.
- The Playwright offline test.
- Creating the R2 bucket, configuring database backups, and the restore drill. The runbook in Task 15 describes them.
- Final consent wording and the ethics committee answer.

## Global Constraints

- Java 17, Spring Boot 3.3.6. No new framework beyond `software.amazon.awssdk:s3` (version through `software.amazon.awssdk:bom` 2.61.7).
- **Migrations:**
  - Flyway files start at `V18__`, in this plan's task order.
  - Every migration runs on MySQL 8.4 and on H2 `MODE=MySQL`.
  - Each task that adds a migration also updates `FlywayOnH2IntegrationTest`'s expected version.
- **Module APIs:** only a module's root package is visible to other modules. Every type another module uses (records, enums, events, services) lives in the root package, never in `model/`, `service/` or `media/`.
- **Modules:** `ModularityTest`'s expected set grows with each new module. Final set: `{shared, identity, marketplace, catalogue, audit, evidence, assessment, scoring, pilot}`. Cross-module references are by id; there are no JPA relations across modules.
- **Errors:**
  - All errors use the existing `GlobalExceptionHandler` JSON shape.
  - New: `shared.ConflictException` → 409 and `shared.NotConfiguredException` → 503.
  - Existing: `IllegalArgumentException` → 400, `ResourceNotFoundException` → 404, `AccessDeniedException` → 403.
- **Endpoint tests:** every new endpoint gets MockMvc authorization tests plus at least one real-HTTP (`TestRestTemplate`) assertion (spec 6).
- **Time:** all server time comes from an injected `java.time.Clock`, always UTC. `device_captured_at` is never used for any decision (spec 4.4).
- **Test data:** integration tests share one in-memory database. Every test creates its own trades, tasks, users and phone numbers with unique values through `support.PilotFixtures` (Task 5). No test may depend on rows another test class created, and none may read or change the catalogue's `ELECTRICIAN` seed rows. This is the lesson from PR #2's CI failures.
- **Secrets** come from environment variables only: `AUDIT_PSEUDONYM_KEY`, `PILOT_EXPORT_KEY`, `MEDIA_S3_*`. `application-test.yml` holds fixed test values.
- **Phone format:** 10-digit Indian mobile, `^[6-9]\d{9}$`. **PIN format:** `^\d{6}$`.
- **Spec values used verbatim:**
  - Lockout: 5 failures → 15 minutes.
  - Photos: at most 4 per item, 2 MB each, `image/jpeg` and `image/webp` only.
  - Presigned URLs live 5 minutes.
  - Assessments are due after 72 hours.
  - Audit sample rate: 20%.
  - VCI: `halfLife = 365` days, `k = 2`, `prior = 0.5`; levels shown only when `n_eff ≥ 3`; `formulaVersion = "vci-2"`.

## Review Focus

1. **An offline retry repeats a request that already succeeded.** This applies to `PUT /evidence/{id}`, `POST …/media-uploads` (same `mediaId`) and `POST …/submit`. Expected: the original result again, no second row, and no extra photo slot used. Tests: Tasks 6, 7 and 8.
2. **`GET /workers/{id}/competency` falls through to the public `GET /api/v1/workers/**` rule.** Expected: anonymous gets 401, not a score. Test: Task 11, `anonymousCompetencyIs401NotPublic`.
3. **The capturer is also the worker's supervising mentor.** Expected: never assigned to their own capture, and blocked from assessing it even if a row exists. Tests: Task 9 `capturerIsNeverAssignedEvenAsSupervisor`, Task 10 `capturerIs403EvenIfAssigned`.
4. **A shared phone, with the correct PIN typed during a lockout.** Expected: still rejected until 15 minutes pass, and the counter can't be reset by a success during the lock. Test: Task 3.
5. **The phone's clock is wrong (years ahead or behind).** Expected: stored for display, ignored for recency, due dates and the 7-day window. Tests: Task 6 `deviceTimeIsStoredButServerTimeIsUsed`, Task 11 `deviceTimeDoesNotChangeTheScore`.

## Calls this plan makes (for the owner to check)

- **Token identity:** the token's subject becomes the user id instead of the email (Task 2), because workers have no email.
  - Tokens issued before the deploy stop working, so users log in once more.
- **PIN login for all staff roles:** WORKER, MENTOR and ASSESSOR all log in with phone + PIN at `POST /auth/pin-login`. The spec names only `/auth/worker-login`, but mentors are tradespeople too.
- **Lockout replies are generic:** a locked account gets the same "Invalid phone or PIN" reply as a wrong PIN, so a phone number can't be probed. The coordinator sees the lock and can reset the PIN.
- **Worker onboarding links an existing listing:** `POST /admin/workers` links a marketplace listing the admin has already created with `POST /workers`. That keeps identity from writing marketplace data.
- **Synchronous assignment:** the `EvidenceSubmitted` listener runs inside the submit transaction. It's atomic and no event can be lost, at the cost of a slightly slower submit.
- **Audit is called directly:** modules call `AuditService.record` instead of audit listening to their events, because listening would create a module cycle.
- **NEEDS_MORE is resubmitted as new evidence:** the worker sends a new evidence item (a new UUID) for the same task; the old one stays excluded.
- **When rating is required:** rating is required only for `APPROVED`. `REJECTED` and `NEEDS_MORE` require a comment, so the worker learns why.
- **The 7-day rule** (spec 4.5): an item counts when it has no `REJECTED` or `NEEDS_MORE`, at least one `APPROVED`, and either every assigned rater has assessed it or 7 days have passed since submission.
- **Level bands** (not in the spec; for the mentors to tune):
  - `SUPERVISED_ONLY` below 0.55, `LEVEL_2` from 0.55, `LEVEL_3` from 0.70, `LEVEL_4` from 0.85.
  - `NOT_ENOUGH_EVIDENCE` when no task has `n_eff ≥ 3`.
- **Audit and pseudonyms:** audit rows store a WORKER actor only as an HMAC pseudonym, never the raw user id. The audit table can then stay INSERT-only and still meet withdrawal (spec 7.2 asked to rewrite actor ids, which an INSERT-only table can't do).
- **WebP width and height** are left null. Java's ImageIO can't read WebP, and they're display-only.
- **The real R2 adapter's integration test** runs only when the `MEDIA_S3_*` variables are set (locally, or as GitHub secrets on the MySQL job). Until the owner adds the secrets, CI covers the adapter's offline presigning but not real storage calls. This is a disclosed gap, not a skipped test.

---

### Task 1: Audit module

**Files:**
- Create: `src/main/resources/db/migration/V18__create_audit_events.sql`, `src/main/java/com/handymanhub/audit/{AuditActor,AuditService}.java`, `src/main/java/com/handymanhub/audit/model/AuditEvent.java`, `src/main/java/com/handymanhub/audit/repository/AuditEventRepository.java`, `src/main/java/com/handymanhub/shared/{ConflictException,NotConfiguredException}.java`, `src/main/java/com/handymanhub/shared/config/ClockConfig.java`, `src/test/java/com/handymanhub/support/{MutableClock,ClockTestConfig}.java`
- Modify: `shared/web/GlobalExceptionHandler.java`, `AbstractIntegrationTest.java` (`@Import(ClockTestConfig.class)`), `application.yml`, `src/test/resources/application-test.yml`, `ModularityTest`, `FlywayOnH2IntegrationTest` (→ "18")
- Test: `src/test/java/com/handymanhub/audit/AuditServiceIntegrationTest.java`

**Interfaces:**
- Produces:
  - `record AuditActor(Long userId, String role)` with `static AuditActor system()` (userId null, role `"SYSTEM"`). There is deliberately no `of(User)`: `audit` must not depend on `identity`, which calls it. Callers write `new AuditActor(u.getId(), u.getRole().name())`.
  - `AuditService.record(AuditActor actor, String action, String entityType, String entityId, Map<String, Object> details)`.
  - `shared.ConflictException(String)` → 409; `shared.NotConfiguredException(String)` → 503.
  - `@Bean Clock clock()` = `Clock.systemUTC()`.
  - Test sources: `MutableClock` (`set(Instant)`, `advance(Duration)`), registered as the `@Primary` clock by `ClockTestConfig`.

Table `audit_events` columns:
- `id BIGINT AI`
- `at DATETIME(6)`
- `actor_user_id BIGINT NULL`
- `actor_role VARCHAR(20)`
- `actor_pseudonym CHAR(64) NULL`
- `action VARCHAR(60)`
- `entity_type VARCHAR(40)`
- `entity_id VARCHAR(64)`
- `details_json TEXT`

For a WORKER actor, `actor_user_id` is NULL and `actor_pseudonym = hex(HMAC-SHA256(audit.pseudonym-key, "user:" + id))`. Other roles store `actor_user_id` and no pseudonym. `audit.pseudonym-key: ${AUDIT_PSEUDONYM_KEY:}`; startup fails with `IllegalStateException("AUDIT_PSEUDONYM_KEY must be set")` when it is blank, as `JwtUtil` does for its secret. The repository extends `Repository<AuditEvent, Long>` (not `JpaRepository`) and declares only `save` and `findByEntityTypeAndEntityIdOrderByIdAsc`. Every entity column is `updatable = false`.

- [ ] **Step 1: Write failing tests**

```java
@Test void recordsStaffActorById()                 // actor (7, "ADMIN") → row actorUserId 7, actorPseudonym null, action/entity/details round-trip
@Test void workerActorIsStoredOnlyAsPseudonym()     // actor (9, "WORKER") → actorUserId null, pseudonym 64 hex chars, same input → same pseudonym
@Test void repositoryOffersNoUpdateOrDelete()       // reflection: no AuditEventRepository method name starts with "delete", and it is not a CrudRepository
@Test void conflictExceptionIs409AndNotConfiguredIs503()   // via a test-only controller or the handler directly: status + JSON shape {status, message}
```

- [ ] **Step 2: Run** `sh ./mvnw -q -B test -Dtest=AuditServiceIntegrationTest`. Expected: compile failure, because `com.handymanhub.audit` does not exist.
- [ ] **Step 3: Implement** the migration, entity, repository, `AuditActor` and `AuditService` (serialise details with the context's `ObjectMapper`), the two exceptions with their handlers, `ClockConfig`, and the test clock.
- [ ] **Step 4: Run** the full suite, `sh ./mvnw -q -B test`. Expected: all pass, with `ModularityTest` now expecting `audit`.
- [ ] **Step 5: Commit** `feat: append-only audit log with pseudonymous worker actors`

### Task 2: Tokens identify users by id

**Files:**
- Modify: `identity/security/JwtUtil.java`, `identity/security/JwtFilter.java`
- Test: `src/test/java/com/handymanhub/security/JwtUtilTest.java`, `src/test/java/com/handymanhub/integration/TokenSubjectIntegrationTest.java` (new)

**Interfaces:**
- Produces:
  - `JwtUtil.generateToken(User)` sets the subject to `String.valueOf(user.getId())` and keeps the `role`, `name` and `userId` claims.
  - `JwtUtil.extractUserId(String token)` returns `Long` parsed from the subject. A non-numeric subject means the token is invalid.
  - `JwtUtil.isTokenValid(String token, User user)`.
  - `JwtFilter` loads the user with `findById`.
- Unchanged: email and password login, and `UserDetailsService` by email.

- [ ] **Step 1: Write failing tests**

```java
// JwtUtilTest
@Test void subjectIsTheUserId()                 // generateToken(user id 42) → parsed subject "42"
@Test void tokenWithNonNumericSubjectIsInvalid()   // a token signed with the same key, subject "a@b.com" → isTokenValid false
// TokenSubjectIntegrationTest
@Test void tokenFromBeforeTheChangeGets401()    // email-subject token signed with the test secret → GET /api/v1/bookings → 401 JSON
@Test void customerLoginStillWorksEndToEnd()    // register → token → GET /api/v1/bookings → 200
```

- [ ] **Step 2: Run** `sh ./mvnw -q -B test -Dtest='JwtUtilTest,TokenSubjectIntegrationTest'`. Expected: `subjectIsTheUserId` and `tokenFromBeforeTheChangeGets401` fail.
- [ ] **Step 3: Implement** the subject change and the `findById` lookup. Keep the cached `JwtParser`.
- [ ] **Step 4: Run** the full suite. Expected: all pass.
- [ ] **Step 5: Commit** `refactor: tokens identify users by id so phone-only accounts can log in`

### Task 3: Phone + PIN login with lockout

**Files:**
- Create: `V19__add_pin_login_to_users.sql`, `identity/service/PinLoginService.java`, `identity/dto/request/PinLoginRequestDto.java`
- Modify: `identity/User.java` (`phone`, `pinHash`, `failedLogins`, `lockedUntil`), `identity/repository/UserRepository.java`, `identity/controller/AuthController.java`, `identity/security/SecurityConfig.java` (permit `POST /api/v1/auth/pin-login`), `identity/security/RateLimitFilter.java` (rate-limit that path), `FlywayOnH2IntegrationTest` (→ "19")
- Test: `src/test/java/com/handymanhub/integration/PinLoginIntegrationTest.java`, `RateLimitFilterTest`

**Interfaces:**
- Consumes: `AuditService` (Task 1), `MutableClock`.
- Produces:
  - `POST /api/v1/auth/pin-login` with `{phone, pin}` → 200 `AuthResponseDto` (token, refreshToken, role, name, customerId null).
  - `UserRepository.findByPhone(String)`.
  - `UserRepository.incrementFailedLogins(Long id)`: one `UPDATE … SET failed_logins = failed_logins + 1`, so concurrent failures can't be lost.

V19 changes `users`:
- `email` becomes NULL-able.
- Adds `phone VARCHAR(10) NULL UNIQUE`, `pin_hash VARCHAR(100) NULL`, `failed_logins INT NOT NULL DEFAULT 0`, `locked_until DATETIME(6) NULL`.
- Adds `CHECK (email IS NOT NULL OR phone IS NOT NULL)`.

Rules:
- Only WORKER, MENTOR and ASSESSOR accounts with a `pin_hash` can PIN-login. Every failure answers 401 `"Invalid phone or PIN"`.
- An unknown phone still runs one BCrypt check against a fixed dummy hash, so its response time doesn't reveal that the number is unregistered.
- The 5th consecutive failure sets `locked_until = now + 15 min`, resets the counter and audits `LOGIN_LOCKED`.
- While locked, every attempt, including the correct PIN, fails and changes nothing.
- A success resets `failed_logins` to 0.

- [ ] **Step 1: Write failing tests**

```java
@Test void correctPinLogsIn()                         // 200, role WORKER, token subject == user id, customerId null
@Test void wrongPinAndUnknownPhoneGiveTheSameAnswer() // both 401, identical message "Invalid phone or PIN"
@Test void fifthFailureLocksForFifteenMinutes()       // 5 wrong → correct PIN 401; clock +14m59s → still 401; +15m01s → 200
@Test void successResetsTheCounter()                  // 4 wrong, 1 right, 4 wrong → next right PIN 200
@Test void malformedPinOrPhoneIs400()                 // "12345", "abcdef", phone "12345" → 400 validation JSON
@Test void pinLoginOverRealHttp()                      // TestRestTemplate: good → 200, bad → 401 JSON
// RateLimitFilterTest
@Test void pinLoginIsRateLimited()
```

Create the PIN user directly through `UserRepository` with a BCrypt PIN; onboarding arrives in Task 5.

- [ ] **Step 2: Run** `sh ./mvnw -q -B test -Dtest='PinLoginIntegrationTest,RateLimitFilterTest'`. Expected: 404 on `/auth/pin-login` and compile errors for the new `User` fields.
- [ ] **Step 3: Implement** V19, the entity fields, `PinLoginService.login(String phone, String pin)` (with its refresh token issued the same way as `AuthService.login`), the controller method, and the security and rate-limit entries.
- [ ] **Step 4: Run** the full suite on H2, then on MySQL. Expected: all pass, Flyway at 19.
- [ ] **Step 5: Commit** `feat: phone and PIN login with per-account lockout`

### Task 4: Consent

**Files:**
- Create: `V20__create_consents.sql`, `identity/{ConsentRegistry,ConsentMethod}.java`, `identity/model/Consent.java`, `identity/repository/ConsentRepository.java`, `identity/controller/ConsentController.java`, `src/main/resources/consent/consent-v1.{hi,en}.md`
- Modify: `SecurityConfig` (permit `GET /api/v1/consent/**`), `application.yml` (`consent.current-version: consent-v1`), `FlywayOnH2IntegrationTest` (→ "20")
- Test: `src/test/java/com/handymanhub/integration/ConsentIntegrationTest.java`

**Interfaces:**
- Consumes: `AuditService`.
- Produces:
  - `enum ConsentMethod { SELF, WITNESSED }`.
  - `ConsentRegistry.record(Long workerUserId, String version, String language, ConsentMethod method, Long witnessUserId) → Long consentId`.
  - `ConsentRegistry.hasActiveConsent(Long workerUserId) → boolean`.
  - `ConsentRegistry.withdraw(Long workerUserId)`, idempotent.
  - `GET /api/v1/consent/current?lang=hi|en` → `{version, language, text}`.

Table `consents` follows spec 4.2, with `CHECK method IN ('SELF','WITNESSED')` and `CHECK language IN ('hi','en')`.

Rules:
- The user must be a WORKER.
- `version` must equal `consent.current-version`.
- `WITNESSED` requires a witness who is an ADMIN or MENTOR and is not the worker. `SELF` must have no witness.
- Only one consent can be active (`withdrawn_at` NULL) at a time; recording another → 409 `"Worker already has active consent"`.
- Recording audits `CONSENT_RECORDED`.

The two text files are marked `DRAFT — wording to be approved by the owner and the ethics committee` on their first line.

- [ ] **Step 1: Write failing tests**

```java
@Test void recordsWitnessedConsent()            // active == true
@Test void witnessedNeedsAWitness()             // 400 "A witnessed consent needs a witness"
@Test void selfConsentHasNoWitness()            // 400
@Test void witnessMustBeStaffAndNotTheWorker()  // customer witness → 400; worker as own witness → 400
@Test void staleVersionIsRejected()             // "consent-v0" → 400
@Test void secondActiveConsentIs409()
@Test void withdrawThenRecordAgainWorks()
@Test void currentTextIsPublicInHindiAndEnglish()   // anonymous GET → 200 for hi and en; lang=fr → 400
```

- [ ] **Step 2: Run** `sh ./mvnw -q -B test -Dtest=ConsentIntegrationTest`. Expected: compile failure.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the full suite. Expected: all pass.
- [ ] **Step 5: Commit** `feat: versioned, witnessed worker consent`

### Task 5: Admin onboarding and PIN reset (+ test fixtures)

**Files:**
- Create: `identity/service/OnboardingService.java`, `identity/controller/AdminOnboardingController.java`, request and response DTOs under `identity/dto/`, `src/test/java/com/handymanhub/support/PilotFixtures.java`
- Modify: `identity/service/RefreshTokenService.java` (`revokeAllFor(Long userId)`), `AbstractIntegrationTest` (import `PilotFixtures`)
- Test: `src/test/java/com/handymanhub/integration/AdminOnboardingIntegrationTest.java`

**Interfaces:**
- Consumes: `ProfileProvisioning` (Phase 0), `ConsentRegistry`, `AuditService`, `PinLoginService`.
- Produces (endpoints, all ADMIN-only through the existing `/api/v1/admin/**` rule):
  - `POST /api/v1/admin/mentors` with `{name, phone, pin, tradeId, yearsExperience}` → 201 `{userId, mentorProfileId}`.
  - `POST /api/v1/admin/assessors` with `{name, phone, pin}` → 201 `{userId}`.
  - `POST /api/v1/admin/workers` with `{name, phone, pin, workerId, supervisingMentorProfileId, district, preferredLanguage, consent:{version, language, method, witnessUserId}}` → 201 `{userId, workerProfileId}`.
  - `PUT /api/v1/admin/workers/{workerProfileId}/supervisor` with `{mentorProfileId}` → 204. It reassigns the supervising mentor when one drops out (spec risk table). It affects only assignments made after the change.
  - `POST /api/v1/admin/users/{userId}/pin` with `{pin}` → 204. It clears the lockout and revokes all the user's refresh tokens (the runbook's "phone lost" step). It applies only to PIN roles; others → 400.
- Produces (test fixtures):
  - `PilotFixtures` methods, each creating unique rows through the real services and returning tokens from real PIN login:
    - `trade()` → `TradeRef(tradeId, code)`
    - `task(tradeId, int difficulty, boolean safetyCritical)` → `TaskRef(taskId, code)`
    - `mentor(tradeId)` → `TestStaff(userId, mentorProfileId, phone, pin, token)`
    - `assessor()` → `TestStaff`
    - `admin()` → `TestStaff`
    - `customer()` → `TestCustomer(userId, customerId, token)`
    - `worker(Long supervisingMentorProfileId)` → `TestWorker(userId, workerProfileId, workerListingId, phone, pin, token)`, consent included. The `Test` prefix keeps these apart from `ProfileDirectory`'s `WorkerRef` and `MentorRef` (Task 6).

Rules:
- `POST /admin/workers` creates the user, profile and consent in **one transaction**. Any rule failure leaves nothing behind.
- A duplicate phone → 409 `"Phone already registered"`.
- Each endpoint audits `MENTOR_ONBOARDED`, `ASSESSOR_ONBOARDED`, `WORKER_ONBOARDED`, `SUPERVISOR_CHANGED` or `PIN_RESET`.

- [ ] **Step 1: Write failing tests**

```java
@Test void onboardedWorkerCanPinLoginAndHasConsent()
@Test void failedConsentLeavesNoUserBehind()          // customer as witness → 400; findByPhone(phone) empty
@Test void duplicatePhoneIs409()
@Test void mentorAndAssessorCanPinLogin()
@Test void nonAdminsGet403()                         // customer token and mentor token → 403 (MockMvc), mentor also over real HTTP
@Test void pinResetUnlocksAndRevokesRefreshTokens()  // lock account, reset → new PIN works, old refresh token → 401
@Test void pinResetRejectsCustomerAccounts()         // 400
@Test void supervisorCanBeReassigned()               // unknown mentor profile → 400
@Test void onboardingIsAudited()
```

- [ ] **Step 2: Run** `sh ./mvnw -q -B test -Dtest=AdminOnboardingIntegrationTest`. Expected: 404s and compile errors.
- [ ] **Step 3: Implement** the service, the controller, `revokeAllFor`, and `PilotFixtures`.
- [ ] **Step 4: Run** the full suite. Expected: all pass.
- [ ] **Step 5: Commit** `feat: admin onboarding for workers, mentors and assessors`

### Task 6: Evidence drafts with idempotent PUT

**Files:**
- Create: `V21__create_evidence.sql`, `evidence/{EvidenceSubmitted,EvidenceQueries}.java`, `evidence/model/{Evidence,EvidenceMedia,CaptureMode,EvidenceStatus}.java`, `evidence/repository/*`, `evidence/service/EvidenceService.java`, `evidence/controller/EvidenceController.java`, `evidence/dto/*`, `identity/ProfileDirectory.java`
- Modify: `catalogue/TradeCatalogue.java` (`findTask`), `SecurityConfig` (`/api/v1/evidence/**` → `hasAnyRole(WORKER, MENTOR, ADMIN)`), `ModularityTest`, `FlywayOnH2IntegrationTest` (→ "21")
- Test: `src/test/java/com/handymanhub/integration/EvidenceCreateIntegrationTest.java`

**Interfaces:**
- Consumes: `ConsentRegistry.hasActiveConsent`, `AuditService`, `PilotFixtures`.
- Produces:
  - `TradeCatalogue.findTask(Long taskId) → Optional<TaskInfo>`, where `record TaskInfo(Long taskId, Long tradeId, String code, String nameEn, String nameHi, int difficulty, boolean safetyCritical, String rubricJson)`.
  - `ProfileDirectory.workerByUserId(Long)` and `workerByProfileId(Long)` → `Optional<WorkerRef(Long workerProfileId, Long userId, Long workerListingId, Long supervisingMentorProfileId)>`.
  - `ProfileDirectory.mentorByUserId(Long)` → `Optional<MentorRef(Long mentorProfileId, Long userId, Long tradeId)>`.
  - `PUT /api/v1/evidence/{id}` with `{workerProfileId?, taskId, deviceCapturedAt?, note?}` → 201 (new) or 200 (identical retry), body `EvidenceDto`.
  - `GET /api/v1/evidence/{id}`, readable by the capturer, the worker, and ADMIN. Assigned mentors see evidence through their queue (Task 10), never here: `evidence` must not depend on `assessment`, which depends on it.

Table `evidence`:
- `id CHAR(36) PK`
- `worker_profile_id FK`, `task_id FK`, `booking_id NULL`
- `capture_mode`, `captured_by_user_id FK`
- `device_captured_at NULL`, `server_received_at`, `submitted_at NULL`
- `note VARCHAR(500) NULL`
- `status` (`DRAFT`/`SUBMITTED`/`WITHDRAWN`)
- `duplicate_media BOOLEAN DEFAULT FALSE`
- `version INT` (`@Version`)

Table `evidence_media`:
- `id CHAR(36) PK`
- `evidence_id FK`
- `object_key VARCHAR(200) UNIQUE`
- `sha256 CHAR(64) NULL`
- `mime VARCHAR(20)`, `bytes INT`, `width INT NULL`, `height INT NULL`
- `status` (`PENDING`/`VERIFIED`)
- `created_at`
- `UNIQUE (evidence_id, sha256)`

Rules:
- The capture mode comes from the role: WORKER → `SELF` (the worker profile is the actor's own; a different `workerProfileId` → 403), MENTOR → `ASSISTED` (`workerProfileId` required; the task's trade must equal the mentor's trade, else 403).
- The worker needs active consent, else 403 `"Worker has no active consent"`.
- `server_received_at = clock.now()`.
- Existing id:
  - The same capturer with the same `(workerProfileId, taskId, deviceCapturedAt, note)` gets 200 and the existing row.
  - Anything else → 409 `"Evidence {id} already exists with different content"`.
- Two identical PUTs racing: catch the primary-key violation, re-read, and apply the same comparison.
- Creation audits `EVIDENCE_CREATED`.

- [ ] **Step 1: Write failing tests**

```java
@Test void workerCreatesOwnDraft()                     // 201, status DRAFT, captureMode SELF
@Test void identicalRetryReturnsTheSameRow()           // second PUT 200, same serverReceivedAt, evidence count for id == 1
@Test void differentContentWithTheSameIdIs409()
@Test void concurrentIdenticalPutsCreateOneRow()        // 2 threads, CountDownLatch start → statuses {201, 200}, one row
@Test void workerCannotCaptureForAnotherWorker()       // 403
@Test void mentorCaptureIsAssisted()                    // 201, captureMode ASSISTED, capturedBy = mentor user
@Test void mentorOfAnotherTradeIs403()
@Test void noActiveConsentIs403()
@Test void customerAndAssessorAre403()
@Test void malformedIdIs400()                           // PUT /evidence/not-a-uuid
@Test void deviceTimeIsStoredButServerTimeIsUsed()      // deviceCapturedAt = now + 730 days → stored as sent; serverReceivedAt == clock now
@Test void idempotentPutOverRealHttp()                  // 201 then 200
```

- [ ] **Step 2: Run** `sh ./mvnw -q -B test -Dtest=EvidenceCreateIntegrationTest`. Expected: compile failure.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the full suite on H2, and on MySQL for the concurrency test. Expected: all pass.
- [ ] **Step 5: Commit** `feat: evidence drafts with idempotent client-generated ids`

### Task 7: Presigned photo uploads

**Files:**
- Create: `evidence/media/{MediaStore,S3MediaStore,InMemoryMediaStore,MediaStoreConfig}.java`, the media-upload DTOs
- Modify: `pom.xml` (import `software.amazon.awssdk:bom` 2.61.7; add `software.amazon.awssdk:s3`), `EvidenceService`, `EvidenceController`, `application.yml` (`media.store`, `media.s3.{endpoint,region,bucket,access-key-id,secret-access-key}` from `MEDIA_S3_*`), `application-test.yml` (`media.store: memory`), `application-prod.yml` and `application-railway.yml` (`media.store: s3`)
- Test: `src/test/java/com/handymanhub/integration/MediaUploadIntegrationTest.java`, `src/test/java/com/handymanhub/evidence/S3MediaStoreTest.java`, `src/test/java/com/handymanhub/evidence/S3MediaStoreIntegrationTest.java`

**Interfaces:**
- Produces `MediaStore`:
  - `URI presignPut(String key, String contentType, long contentLength, Duration ttl)`
  - `URI presignGet(String key, Duration ttl)`
  - `byte[] fetch(String key)` (a missing object → `ResourceNotFoundException`)
  - `void put(String key, byte[] bytes, String contentType)`
  - `void delete(String key)`
- `S3MediaStore` uses `S3Presigner` and `S3Client` with endpoint override, region `auto` and path-style access, which R2 needs.
- `InMemoryMediaStore` returns `memory://{key}` URLs; tests upload by calling `put` directly.
- With `media.store=s3` and a blank bucket or endpoint, startup fails with `IllegalStateException("MEDIA_S3_BUCKET and MEDIA_S3_ENDPOINT must be set")`.
- `POST /api/v1/evidence/{id}/media-uploads` with `{mediaId, contentType, bytes}` → 201 `{mediaId, uploadUrl, method: "PUT", headers: {"Content-Type": …}, expiresAt}`.

Rules:
- Only the capturer may upload, and only to a `DRAFT`.
- `mediaId` must be a UUID. The object key is server-built as `evidence/{evidenceId}/{mediaId}`.
- A known `mediaId` returns a fresh URL for the same key and row; there is no new row.
- New media rule failures:
  - It would be the 5th photo → 409 `"At most 4 photos per evidence"`.
  - Content type outside `image/jpeg`, `image/webp` → 400.
  - `bytes` outside `1 … 2_097_152` → 400.
- URLs expire after 5 minutes.
- A new row is `PENDING`.

- [ ] **Step 1: Write failing tests**

```java
// MediaUploadIntegrationTest
@Test void capturerGetsAFiveMinutePutUrl()          // expiresAt == clock now + 5 min; key contains evidence id and mediaId
@Test void retryWithTheSameMediaIdAddsNoRow()        // two calls → one media row, 4-photo budget unchanged
@Test void fifthPhotoIs409()
@Test void unsupportedTypeIs400()                    // "application/pdf", "image/png"
@Test void overTwoMegabytesIs400()                   // 2_097_153
@Test void onlyTheCapturerMayUpload()                 // another worker → 403
@Test void submittedEvidenceTakesNoMorePhotos()       // 409 (submit arrives in Task 8; mark the row SUBMITTED through the repository here)
// S3MediaStoreTest (offline, no network)
@Test void presignedPutSignsContentTypeAndLength()  // URL query has X-Amz-SignedHeaders containing content-length and content-type
@Test void presignedUrlExpiresAfterTtl()            // X-Amz-Expires=300
// S3MediaStoreIntegrationTest: @EnabledIfEnvironmentVariable(named = "MEDIA_S3_BUCKET", matches = ".+")
@Test void putFetchDeleteRoundTrip()
@Test void presignedPutAcceptsAnHttpUpload()        // java.net.http PUT to the URL → 200, fetch returns the bytes
```

- [ ] **Step 2: Run** `sh ./mvnw -q -B test -Dtest='MediaUploadIntegrationTest,S3MediaStoreTest'`. Expected: compile failure.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the full suite. Expected: all pass, with `S3MediaStoreIntegrationTest` reported as skipped when the variables are unset. Write that in the commit body.
- [ ] **Step 5: Commit** `feat: presigned photo uploads to S3-compatible storage`

### Task 8: Submit, with photo verification, cleaning and hashing

**Files:**
- Create: `evidence/media/MediaInspector.java`
- Modify: `EvidenceService` (`submit`), `EvidenceController`
- Test: `src/test/java/com/handymanhub/evidence/MediaInspectorTest.java`, `src/test/java/com/handymanhub/integration/EvidenceSubmitIntegrationTest.java`

**Interfaces:**
- Consumes: `MediaStore` (Task 7).
- Produces:
  - `MediaInspector.sniff(byte[]) → Optional<String>` (`image/jpeg` for `FF D8 FF`; `image/webp` for `RIFF????WEBP`).
  - `MediaInspector.stripMetadata(byte[] bytes, String mime) → byte[]`. For JPEG it drops `APP1` (`FFE1`) and `APP13` (`FFED`) segments before SOS. For WebP it drops the `EXIF` and `XMP ` chunks, clears the VP8X EXIF and XMP flag bits, and rewrites the RIFF size. A truncated or invalid file → `IllegalArgumentException`.
  - `POST /api/v1/evidence/{id}/submit` → 200 `EvidenceDto`.
  - Event `record EvidenceSubmitted(UUID evidenceId, Long workerProfileId, Long workerUserId, Long taskId, Long tradeId, Long capturedByUserId, Long supervisingMentorProfileId, Instant submittedAt)`, published once with `ApplicationEventPublisher`.

Rules, in order:
1. Only the capturer may submit. A `SUBMITTED` item gets 200 unchanged, with no event (an offline retry). A `WITHDRAWN` item → 409.
2. At least one photo is required, else 409 `"Add at least one photo"`.
3. For each `PENDING` photo:
   - Fetch it; a missing object → 409 `"Photo {mediaId} was not uploaded"`.
   - Over 2 MB → 400.
   - The sniffed type must equal the declared type, else 400 `"Photo {mediaId} is not {mime}"`.
   - Strip the metadata, `put` the cleaned bytes back, store their SHA-256 and set `VERIFIED`. JPEG width and height come from ImageIO; WebP's stay null.
4. The same hash twice in one item → 409 `"The same photo was added twice"`.
5. If a `VERIFIED` photo with the same hash belongs to another worker's evidence, set `duplicate_media = true` and audit `MEDIA_RECYCLED`.
6. Set `status = SUBMITTED` and `submitted_at = clock.now()`, publish `EvidenceSubmitted`, and audit `EVIDENCE_SUBMITTED`.

All of this runs in one transaction.

- [ ] **Step 1: Write failing tests.** Build the fixtures in code: a JPEG written by `ImageIO` with a hand-built `APP1 "Exif\0\0"` segment inserted after SOI, and a minimal VP8X WebP with an `EXIF` chunk built from bytes.

```java
// MediaInspectorTest
@Test void sniffsJpegAndWebpButNotPng()
@Test void stripsExifFromJpegAndTheImageStillDecodes()   // no "Exif" bytes left; ImageIO.read gives the same width/height
@Test void stripsExifChunkFromWebpAndFixesHeaders()      // no "EXIF" chunk; RIFF size == length − 8; VP8X EXIF flag cleared
@Test void cleanFilesComeBackByteIdentical()
@Test void truncatedFileIsRejected()
// EvidenceSubmitIntegrationTest
@Test void submitVerifiesCleansAndHashes()        // stored sha256 == sha256(store.fetch(key)); fetched bytes contain no "Exif"
@Test void resubmitIsANoOp()                      // 200, same submittedAt, one event recorded (@RecordApplicationEvents)
@Test void submitWithoutPhotosIs409()
@Test void notUploadedPhotoIs409()
@Test void pngDeclaredAsJpegIs400()
@Test void samePhotoTwiceIs409()
@Test void recycledPhotoFromAnotherWorkerIsFlagged()   // duplicate_media true, submit still 200
@Test void onlyTheCapturerMaySubmit()                 // 403
```

- [ ] **Step 2: Run** `sh ./mvnw -q -B test -Dtest='MediaInspectorTest,EvidenceSubmitIntegrationTest'`. Expected: compile failure.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the full suite. Expected: all pass.
- [ ] **Step 5: Commit** `feat: submit verifies, cleans and hashes evidence photos`

### Task 9: Mentor assignment with conflict-of-interest rules

**Files:**
- Create: `V22__create_assessment_tables.sql`, `assessment/Decision.java` (root: scoring and pilot read it), `assessment/model/{AssessmentAssignment,Assessment,AssignmentReason,AssignmentStatus}.java`, `assessment/repository/*`, `assessment/service/{AssignmentService,SecondRaterSampler,RandomSecondRaterSampler}.java`, `assessment/controller/AssessmentBacklogController.java`
- Modify: `identity/ProfileDirectory.java` (`lockMentorsOfTrade`), `ModularityTest`, `FlywayOnH2IntegrationTest` (→ "22")
- Test: `src/test/java/com/handymanhub/integration/AssignmentIntegrationTest.java`

**Interfaces:**
- Consumes: `EvidenceSubmitted` (Task 8), `AuditService`.
- Produces:
  - `ProfileDirectory.lockMentorsOfTrade(Long tradeId) → List<MentorRef>` (`@Lock(PESSIMISTIC_WRITE)`, `Propagation.MANDATORY`).
  - `SecondRaterSampler.sampleForAudit(UUID evidenceId) → boolean`; the default draws `Random.nextDouble() < 0.20`. Tests replace the bean with a fixed answer.
  - `GET /api/v1/admin/assessment-backlog` (ADMIN) → `{open:[{evidenceId, mentorProfileId, reason, dueAt, overdue}], singleRater:[evidenceId], unassigned:[evidenceId]}`.

Table `assessment_assignments`:
- `id`, `evidence_id CHAR(36) FK`, `mentor_profile_id FK`
- `assigned_at`, `due_at`
- `reason` (`PRIMARY`/`SECOND_RATER`/`AUDIT`)
- `status` (`OPEN`/`DONE`/`CANCELLED`)
- `UNIQUE (evidence_id, mentor_profile_id)`

Table `assessments` follows spec 4.2, keyed by `mentor_profile_id`, with `UNIQUE (supersedes_id)`. It's written in Task 10.

Algorithm (`@EventListener`, synchronous, inside the submit transaction). This is the one place the plan spells out logic, because the spec's rules don't fix the tie-breaks:

```
mentors   = lockMentorsOfTrade(tradeId)
eligible  = mentors − {m : m.userId == capturedByUserId} − {already assigned to this evidence}
load(m)   = count of m's OPEN assignments;  leastLoaded(S) = min over S by (load, mentorProfileId)
if supervisingMentorProfileId ∈ eligible:
    PRIMARY = supervisor; SECOND_RATER = leastLoaded(eligible − supervisor)     # rule 2: always a second rater
else:
    PRIMARY = leastLoaded(eligible)
    if sampler.sampleForAudit(evidenceId): AUDIT = leastLoaded(eligible − PRIMARY)   # rule 3
a role whose candidate set is empty is skipped; due_at = now + 72h; audit ASSIGNED per row
no rows at all → audit EVIDENCE_UNASSIGNED (submit still succeeds)
```

- [ ] **Step 1: Write failing tests**

```java
@Test void supervisorIsPrimaryAndASecondRaterIsAlwaysAdded()
@Test void capturerIsNeverAssignedEvenAsSupervisor()   // supervisor captures assisted → supervisor not assigned
@Test void leastLoadedMentorIsChosenAndTiesGoToLowestId()
@Test void sampledEvidenceGetsAnAuditSecondRater()
@Test void unsampledUnsupervisedEvidenceGetsOneRater()
@Test void singleEligibleMentorIsReportedAsSingleRater()
@Test void noEligibleMentorIsReportedUnassignedAndSubmitStillSucceeds()
@Test void mentorsOfOtherTradesAreNeverEligible()
@Test void dueDateIs72HoursAfterSubmission()
@Test void concurrentSubmissionsSpreadTheLoad()       // 2 mentors, 2 workers without supervisors, sampler false, submitted together → one each
@Test void backlogIsAdminOnly()                       // mentor 403 (MockMvc + real HTTP)
```

- [ ] **Step 2: Run** `sh ./mvnw -q -B test -Dtest=AssignmentIntegrationTest`. Expected: compile failure.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the full suite on H2 and on MySQL. The concurrency test must pass on MySQL. Expected: all pass.
- [ ] **Step 5: Commit** `feat: mentor assignment with conflict-of-interest rules`

### Task 10: Review queue and immutable assessments

**Files:**
- Create: `assessment/{AssessmentQueries,AssessmentRecorded}.java`, `assessment/service/AssessmentService.java`, `assessment/controller/AssessmentController.java`, `assessment/dto/*`, `evidence/controller/MyEvidenceController.java`
- Modify: `evidence/EvidenceQueries.java` (`summary`, `photoUrls`), `SecurityConfig` (`/api/v1/assessments/**` → MENTOR; `POST /api/v1/evidence/*/assessments` → MENTOR; `/api/v1/me/evidence` → WORKER)
- Test: `src/test/java/com/handymanhub/integration/AssessmentIntegrationTest.java`

**Interfaces:**
- Consumes: `TradeCatalogue.findTask`, `ProfileDirectory`, and two methods added here to the evidence API (`evidence/EvidenceQueries.java`):
  - `summary(UUID) → Optional<EvidenceSummary(UUID id, Long workerProfileId, Long taskId, String captureMode, Long capturedByUserId, Instant deviceCapturedAt, Instant serverReceivedAt, Instant submittedAt, String note, String status)>`
  - `photoUrls(UUID, Duration ttl) → List<URI>` (wraps `MediaStore.presignGet`; `MediaStore` stays internal to `evidence`).
- Produces:
  - `GET /api/v1/assessments/queue` → the actor's `OPEN` assignments, ordered by `dueAt`. Each item is `{assignmentId, evidenceId, task:{code, nameEn, nameHi, rubricJson}, captureMode, deviceCapturedAt, serverReceivedAt, note, dueAt, overdue, photoUrls}`, with 5-minute GET URLs. It never includes other raters' assessments.
  - `POST /api/v1/evidence/{id}/assessments` with `{decision, rating?, confidence, rubricScores?, comment?, supersedesId?}` → 201.
  - `AssessmentQueries.ratingsFor(Collection<UUID> evidenceIds) → Map<UUID, EvidenceRatings(int assignedRaters, List<RaterAssessment> latestPerRater)>`, where `record RaterAssessment(Long mentorProfileId, Decision decision, Integer rating, int confidence, Instant at)`.
  - `GET /api/v1/me/evidence` (WORKER) → own items: `status`, plus `outcome {decisions, meanRating, comments}` only once every assigned rater has assessed the item or 7 days have passed.
  - Event `AssessmentRecorded(Long assessmentId, UUID evidenceId, Long mentorProfileId, Decision decision)`.

Rules:
- The actor needs an assignment on the evidence (`OPEN` or `DONE`), else 403.
- An actor who is the capturer → 403, even with an assignment.
- `confidence` is 1–5. `rating` is 1–5 and required for `APPROVED`, and must be null otherwise. `REJECTED` and `NEEDS_MORE` require a `comment` (at most 1000 characters).
- With no `supersedesId`, an existing live assessment by this mentor → 409 `"Already assessed; send supersedesId to revise"`. A `supersedesId` must be this mentor's current live assessment, else 409.
- The assignment becomes `DONE`, and `ASSESSMENT_RECORDED` is audited.
- Assessment columns are all `updatable = false`.

- [ ] **Step 1: Write failing tests**

```java
@Test void queueShowsOnlyOwnOpenAssignmentsByDueDate()
@Test void queueNeverShowsOtherRatersAssessments()     // after mentor A assesses, mentor B's queue item has no rating/decision fields
@Test void assignedMentorApproves()                    // 201, assignment DONE
@Test void unassignedMentorIs403()
@Test void capturerIs403EvenIfAssigned()               // insert an assignment row for the capturer directly
@Test void secondAssessmentWithoutSupersedeIs409()
@Test void supersedingOwnLiveAssessmentWorks()         // old row unchanged, latestPerRater returns the new one
@Test void supersedingAnotherMentorsAssessmentIs409()
@Test void approvedNeedsARatingAndRejectedNeedsAComment()   // 400 each
@Test void ratingAndConfidenceOutsideOneToFiveAre400()
@Test void workerSeesTheOutcomeOnlyWhenAllRatersAreDone()
@Test void workersAndCustomersCannotAssess()           // 403, also over real HTTP
```

- [ ] **Step 2: Run** `sh ./mvnw -q -B test -Dtest=AssessmentIntegrationTest`. Expected: compile failure.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the full suite. Expected: all pass.
- [ ] **Step 5: Commit** `feat: mentor review queue and immutable assessments`

### Task 11: VCI v2 scoring, skill card and competency explanation

**Files:**
- Create: `scoring/{VciCalculator,Competency,EvidenceInput,TaskScore,EvidenceTerm,TradeLevel,Level}.java` (root: `pilot` uses them), `scoring/controller/CompetencyController.java`, `src/test/resources/scoring/golden-vci2.json`
- Modify: `evidence/EvidenceQueries.java` (`submittedEvidenceOf`), `catalogue/TradeCatalogue.java` (`findTrade`), `SecurityConfig` (place `GET /api/v1/workers/*/competency` → `hasAnyRole(WORKER, MENTOR, ADMIN)` **before** the public `GET /api/v1/workers/**`; `GET /api/v1/me/skill-card` → WORKER), `ModularityTest`
- Test: `src/test/java/com/handymanhub/scoring/VciCalculatorTest.java`, `src/test/java/com/handymanhub/scoring/VciGoldenFileTest.java`, `src/test/java/com/handymanhub/integration/CompetencyIntegrationTest.java`

**Interfaces:**
- Consumes: `AssessmentQueries.ratingsFor`, `TradeCatalogue.findTask`, `ProfileDirectory`.
- Produces:
  - `EvidenceQueries.submittedEvidenceOf(Long workerProfileId) → List<SubmittedEvidence(UUID id, Long taskId, Instant submittedAt)>`. It excludes `WITHDRAWN`.
  - `VciCalculator.scoreTask(TaskInfo task, List<EvidenceInput> inputs, Instant now) → TaskScore`, where `record EvidenceInput(UUID evidenceId, Instant submittedAt, EvidenceRatings ratings)`.
  - `record TaskScore(Long taskId, String code, int difficulty, boolean safetyCritical, double score, double nEff, int countedEvidence, boolean levelShown, List<EvidenceTerm> terms)`.
  - `record EvidenceTerm(UUID evidenceId, double ageDays, double recency, double confidence, double weight, double rating)`.
  - `VciCalculator.tradeLevel(List<TaskScore>) → TradeLevel(Double tradeScore, Level level, boolean safetyCapped)`.
  - `enum Level { NOT_ENOUGH_EVIDENCE, SUPERVISED_ONLY, LEVEL_2, LEVEL_3, LEVEL_4 }`.
  - `Competency.forWorker(Long workerProfileId) → List<TradeCompetency(Long tradeId, String tradeCode, String nameEn, String nameHi, TradeLevel level, int evidenceCount, List<TaskScore> tasks)>` (in the root package; the controller and the export both use it).
  - `GET /api/v1/me/skill-card` (WORKER) → `{formulaVersion: "vci-2", trades:[{tradeCode, nameEn, nameHi, level, tradeScore, safetyCapped, evidenceCount, tasks:[{code, nameEn, nameHi, score, nEff, levelShown}]}]}`.
  - `GET /api/v1/workers/{workerListingId}/competency` → the same shape, plus `terms` per task. It's readable by the worker themself, ADMIN, and a MENTOR whose trade has evidence from this worker. ASSESSOR and CUSTOMER → 403, anonymous → 401.

Formula, exactly spec 4.5, with the counting rule from "Calls":
- `ageDays = (now − submittedAt) in fractional days`
- `recency = 0.5^(ageDays/365)`
- `rating = (mean APPROVED r − 1)/4`
- `confidence = mean APPROVED confidence / 5`
- `weight = difficulty × recency × confidence`
- `score = (Σ weight·rating + 2·0.5) / (Σ weight + 2)`
- `nEff = (Σw)² / Σw²` (0 when nothing counts)
- `levelShown = nEff ≥ 3`
- Trade score = the difficulty-weighted mean of the task scores with `nEff ≥ 3`. `safetyCapped` is set when any safety-critical task with counted evidence has `score < 0.5`; it forces `SUPERVISED_ONLY`. Bands as in "Calls".

- [ ] **Step 1: Write failing tests**

```java
// VciCalculatorTest (pure, no Spring)
@Test void oneFreshConfidentFiveOnDifficultyThreeScores080()   // assertEquals(0.80, score, 1e-9)
@Test void noEvidenceScoresTheHalfPriorWithNEffZero()
@Test void rejectedEvidenceIsExcludedNotScoredZero()
@Test void needsMoreIsExcluded()
@Test void waitsForEveryRaterUntilSevenDaysPass()      // 1 of 2 raters done: day 6 excluded, day 7 counted
@Test void oldGoodEvidenceNeverLowersTheScore()        // add a 2-year-old 5/5 to a fresh 5/5 → score does not drop
@Test void lowConfidenceNeverLowersTheScore()          // a 5/5 at confidence 3 added to a 5/5 at confidence 5 → score does not drop
@Test void threeEqualItemsHaveNEffThree()
@Test void levelHiddenBelowNEffThree()
@Test void failedSafetyCriticalTaskCapsTheTrade()
@Test void tradeScoreIsDifficultyWeighted()
// VciGoldenFileTest
@Test void matchesTheGoldenFile()                      // input + expected (rounded to 6 dp) in golden-vci2.json; never regenerated by the test
// CompetencyIntegrationTest
@Test void workerSeesOwnSkillCard()
@Test void explanationTermsReproduceTheScore()         // recompute score from returned terms → equals returned score
@Test void anonymousCompetencyIs401NotPublic()         // MockMvc and real HTTP
@Test void assessorAndCustomerAre403()
@Test void otherWorkerAndOtherTradeMentorAre403()
@Test void sameTradeMentorAndAdminCanRead()
@Test void deviceTimeDoesNotChangeTheScore()           // two identical items, device times 2 years apart → equal terms
```

- [ ] **Step 2: Run** `sh ./mvnw -q -B test -Dtest='VciCalculatorTest,VciGoldenFileTest,CompetencyIntegrationTest'`. Expected: compile failure.
- [ ] **Step 3: Implement.** Write the golden file's expected values from a hand calculation of its 3–4 items, shown in a comment block in the test. Don't copy them from the implementation's output.
- [ ] **Step 4: Run** the full suite. Expected: all pass.
- [ ] **Step 5: Commit** `feat: VCI v2 scores with a full explanation`

### Task 12: Blinded practical tests

**Files:**
- Create: `V23__create_practical_tests.sql`, `pilot/model/PracticalTest.java`, `pilot/repository/PracticalTestRepository.java`, `pilot/service/PracticalTestService.java`, `pilot/controller/PracticalTestController.java`, `pilot/PracticalTests.java`
- Modify: `SecurityConfig` (`POST /api/v1/pilot/practical-tests` → ASSESSOR; `GET` → ADMIN, ASSESSOR), `ModularityTest`, `FlywayOnH2IntegrationTest` (→ "23")
- Test: `src/test/java/com/handymanhub/integration/BlindedPracticalTestsIntegrationTest.java`

**Interfaces:**
- Produces:
  - `POST /api/v1/pilot/practical-tests` with `{workerProfileId, taskId, score, conductedAt, notes?}` → 201. `assessor_user_id` is the actor.
  - `GET /api/v1/pilot/practical-tests?workerProfileId=`.
  - `PracticalTests.latestFor(Collection<Long> workerProfileIds) → Map<Long, Map<Long, PracticalTestResult(int score, Instant conductedAt)>>` (worker → task → latest result), used by the export.

Table `practical_tests`:
- `id`
- `worker_profile_id FK`, `task_id FK`, `assessor_user_id FK`
- `score INT CHECK 0–100`
- `conducted_at`
- `notes VARCHAR(1000) NULL`
- `created_at`

Rules:
- `conductedAt` can't be in the future (by the clock), else 400.
- An unknown worker or task → 400.
- Recording audits `PRACTICAL_TEST_RECORDED`.

- [ ] **Step 1: Write failing tests**

```java
@Test void assessorRecordsAResult()
@Test void mentorsWorkersAndCustomersCannotRead()        // 403 each; mentor also over real HTTP
@Test void mentorCannotRecord()                          // 403
@Test void scoreOutsideZeroToHundredIs400()
@Test void futureTestDateIs400()
@Test void unknownWorkerOrTaskIs400()
@Test void practicalTestsNeverAppearInSkillCardOrCompetency()   // response bodies contain no "practical" key or the recorded score field
```

- [ ] **Step 2: Run** `sh ./mvnw -q -B test -Dtest=BlindedPracticalTestsIntegrationTest`. Expected: compile failure.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the full suite. Expected: all pass.
- [ ] **Step 5: Commit** `feat: blinded practical test results`

### Task 13: Pseudonymised pilot export

**Files:**
- Create: `pilot/service/{PilotExportService,Pseudonymiser,Csv}.java`, `pilot/controller/PilotExportController.java`
- Modify: `application.yml` (`pilot.export-key: ${PILOT_EXPORT_KEY:}`), `application-test.yml`, `SecurityConfig` (`/api/v1/pilot/export/**` → ADMIN), `ProfileDirectory` (`allWorkerProfiles()`), `AssessmentQueries` (`allRatings()`, including superseded rows, each flagged)
- Test: `src/test/java/com/handymanhub/integration/PilotExportIntegrationTest.java`

**Interfaces:**
- Consumes: `scoring.Competency`, `AssessmentQueries`, `EvidenceQueries.summary`, `PracticalTests.latestFor`, `ConsentRegistry`.
- Produces:
  - `GET /api/v1/pilot/export/competency.csv`.
  - `GET /api/v1/pilot/export/ratings.csv`.
  - `Pseudonymiser.of(String kind, Long id)` = first 16 hex characters of `HMAC-SHA256(exportKey, kind + ":" + id)`. A blank key → `NotConfiguredException("PILOT_EXPORT_KEY is not configured")` (503).

Exact headers:
- `competency.csv`: `worker_pid,trade_code,task_code,difficulty,safety_critical,task_score,n_eff,counted_evidence,practical_test_score,practical_test_date`
- `ratings.csv`: `evidence_pid,worker_pid,task_code,capture_mode,mentor_pid,assignment_reason,decision,rating,confidence,assessed_at,superseded`

Rules:
- RFC 4180 quoting.
- No names, phones, notes, comments, raw ids or object keys appear.
- Workers without active consent are excluded.
- Each download audits `EXPORT_DOWNLOADED`.

- [ ] **Step 1: Write failing tests**

```java
@Test void exportIsAdminOnly()                       // mentor, assessor → 403; also real HTTP
@Test void missingKeyIs503()                          // @TestPropertySource(pilot.export-key=) in a nested class
@Test void headersAreExact()
@Test void noRawIdsNamesOrPhonesAppear()             // body contains none of the fixture's ids-as-plain-numbers, names, phones
@Test void theSameWorkerHasTheSamePseudonymInBothFiles()
@Test void aDifferentKeyGivesDifferentPseudonyms()   // Pseudonymiser unit check
@Test void supersededRatingsAreIncludedAndFlagged()
```

- [ ] **Step 2: Run** `sh ./mvnw -q -B test -Dtest=PilotExportIntegrationTest`. Expected: compile failure.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the full suite. Expected: all pass.
- [ ] **Step 5: Commit** `feat: pseudonymised pilot data export`

### Task 14: Consent withdrawal

**Files:**
- Create: `pilot/service/ConsentWithdrawalService.java`, `pilot/controller/ConsentWithdrawalController.java`, `evidence/EvidenceWithdrawal.java`, `assessment/AssignmentCancellation.java`
- Test: `src/test/java/com/handymanhub/integration/ConsentWithdrawalIntegrationTest.java`

**Interfaces:**
- Consumes: `ConsentRegistry.withdraw`, `ProfileDirectory.workerByProfileId`. Media deletion happens inside `evidence` (`EvidenceWithdrawal`), so `pilot` never sees `MediaStore`.
- Produces:
  - `POST /api/v1/admin/workers/{workerProfileId}/consent-withdrawal` (ADMIN) → 204, idempotent.
  - `EvidenceWithdrawal.withdrawAllOf(Long workerProfileId) → List<UUID>`. It sets status `WITHDRAWN`, nulls `note` and `device_captured_at`, deletes each media object, and sets its `object_key` to `deleted:{mediaId}`. The SHA-256 is kept for recycled-photo checks; it can't be turned back into the image.
  - `AssignmentCancellation.cancelOpenFor(Collection<UUID> evidenceIds)` sets `OPEN` → `CANCELLED`.

Rules:
- One transaction. A failure deleting from the store rolls everything back and surfaces as 503 `"Could not delete media; retry the withdrawal"`.
- Assessments stay for rater-agreement statistics, now attached to pseudonymous evidence. The worker drops out of both exports through the consent filter (Task 13).
- Withdrawal audits `CONSENT_WITHDRAWN`.

- [ ] **Step 1: Write failing tests**

```java
@Test void withdrawalDeletesTheWorkersPhotos()          // store.fetch(key) → ResourceNotFoundException
@Test void evidenceIsPseudonymised()                    // note and deviceCapturedAt null, status WITHDRAWN
@Test void openAssignmentsLeaveTheMentorQueue()
@Test void newEvidenceIsRefused()                       // PUT → 403 "Worker has no active consent"
@Test void theWorkerLeavesBothExports()
@Test void repeatWithdrawalIsANoOp()                    // 204 again
@Test void storeFailureRollsBackEverything()            // a MediaStore whose delete throws → 503, consent still active
@Test void nonAdminsGet403()
```

- [ ] **Step 2: Run** `sh ./mvnw -q -B test -Dtest=ConsentWithdrawalIntegrationTest`. Expected: 404s and compile errors.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the full suite. Expected: all pass.
- [ ] **Step 5: Commit** `feat: consent withdrawal deletes photos and pseudonymises evidence`

### Task 15: Catalogue admin for tasks and rubrics

**Files:**
- Create: `catalogue/controller/CatalogueAdminController.java`, `catalogue/service/CatalogueAdminService.java`, `catalogue/dto/{TradeRequestDto,TaskRequestDto}.java`
- Modify: `TradeController.java` (drop the "writes come in Phase 1" comment)
- Test: `src/test/java/com/handymanhub/integration/CatalogueAdminIntegrationTest.java`

**Interfaces:**
- Consumes: `AuditService`.
- Produces (all ADMIN-only through `/api/v1/admin/**`):
  - `POST /api/v1/admin/trades` with `{code, nameEn, nameHi}` → 201.
  - `POST /api/v1/admin/trades/{code}/tasks` with `{code, nameEn, nameHi, difficulty, safetyCritical, nosCode?, rubricJson?}` → 201.
  - `PUT /api/v1/admin/tasks/{taskId}` with the same body minus `code` → 200.

Rules:
- Codes match `^[A-Z][A-Z0-9_]{1,59}$`; a duplicate → 409.
- `difficulty` is 1–5.
- `rubricJson`, when present, must parse as a JSON array of `{id, textEn, textHi}` objects with unique `id`s, else 400 `"rubricJson must be an array of {id, textEn, textHi}"`.
- Writes audit `TRADE_CREATED`, `TASK_CREATED` or `TASK_UPDATED`. The task audit records the old and new `difficulty`, because changing it re-weights every score computed from then on (scores are recomputed, not stored).

- [ ] **Step 1: Write failing tests**

```java
@Test void adminCreatesTradeAndTask()                  // then GET /api/v1/trades/{code}/tasks lists it
@Test void duplicateCodeIs409()
@Test void invalidRubricIs400()                        // "{}", "[{\"id\":1}]", duplicate ids
@Test void difficultyOutsideOneToFiveIs400()
@Test void taskUpdateIsAuditedWithOldAndNewDifficulty()
@Test void nonAdminsGet403()                            // mentor, customer; mentor also over real HTTP
```

- [ ] **Step 2: Run** `sh ./mvnw -q -B test -Dtest=CatalogueAdminIntegrationTest`. Expected: 404s and compile errors.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the full suite. Expected: all pass.
- [ ] **Step 5: Commit** `feat: admin management of trades, tasks and rubrics`

### Task 16: End-to-end pilot flow, runbook and README

**Files:**
- Create: `src/test/java/com/handymanhub/integration/PilotFlowRealHttpIntegrationTest.java`, `docs/runbook.md`
- Modify: `README.md`, `.github/workflows/ci.yml` (MySQL job: pass `MEDIA_S3_*` from repository secrets when they're set)

- [ ] **Step 1: Write the end-to-end test** over real HTTP (`TestRestTemplate`), so it runs in both CI jobs:
  1. The admin onboards 2 mentors (same trade) and a worker.
  2. The worker logs in with their PIN and `PUT`s the evidence twice.
  3. The worker requests a media upload twice with the same `mediaId`, and the photo bytes are uploaded with `InMemoryMediaStore.put`.
  4. The worker submits twice.
  5. The primary mentor sees the item in their queue and approves it; the second rater approves it too.
  6. The worker's skill card counts the evidence.

  Assert that exactly 1 evidence row, 1 media row and 2 assessments exist, and the skill card shows `countedEvidence == 1`.
- [ ] **Step 2: Run** `sh ./mvnw -q -B test -Dtest=PilotFlowRealHttpIntegrationTest`. Expected: it passes, since every piece exists by now. If it fails, the failure is a real integration bug. Fix it with its own failing test first.
- [ ] **Step 3: Write the runbook.** `docs/runbook.md`, one page:
  - Restore MySQL from a backup, plus the restore drill to run before onboarding.
  - Rotate `JWT_SECRET`, `AUDIT_PSEUDONYM_KEY`, `PILOT_EXPORT_KEY` and the R2 keys, with the effect of each (rotating the audit key changes worker pseudonyms from then on).
  - Reset a PIN, and handle a lost phone (reset the PIN, which revokes refresh tokens).
  - Create the R2 bucket, with CORS allowing `PUT` from the PWA origin.
  - The production grant: `GRANT SELECT, INSERT ON <db>.audit_events TO '<app user>'` and no `UPDATE` or `DELETE`.
  - What to do when the backlog report shows overdue or unassigned items.
- [ ] **Step 4: Update the README:**
  - The new endpoints and roles.
  - The new environment variables.
  - Known limitations: remove "worker, mentor and assessor accounts can't be created"; add "the access token is still 24 h until the Phase 1B frontend refreshes tokens" and "the real R2 adapter is tested only when `MEDIA_S3_*` secrets are configured".
  - The test count.
- [ ] **Step 5: Run** the full suite on H2 and on MySQL. Expected: all pass.
- [ ] **Step 6: Commit** `test: end-to-end pilot flow over real HTTP; runbook and README`

---

## Phase 1A exit check

- [ ] Both CI jobs are green on the PR.
- [ ] `ModularityTest` passes with modules `{shared, identity, marketplace, catalogue, audit, evidence, assessment, scoring, pilot}`.
- [ ] Flyway reaches version 23 on H2 and MySQL.
- [ ] `PilotFlowRealHttpIntegrationTest` passes on MySQL.
- [ ] The README's endpoint table lists every endpoint added in Tasks 3–15.
- [ ] The Phase 1 exit criterion in spec 8 (a one-week dry run with 2 mentors and 5 volunteer workers, with zero lost or duplicated evidence) is **not** checkable until Phase 1B ships the PWA. Say so in the PR.
