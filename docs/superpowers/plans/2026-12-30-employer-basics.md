# Employer Basics Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

> **Do not start before the pilot has produced its data.** Building earlier fails the platform spec's own anti-goal (§1). The owner also needs a consent version that covers sharing with employers before this is switched on anywhere real.

**Goal:** Admin-created employers post jobs. Workers apply with consent per application. Employers see only their applicants' evidence counts against the job's minimums, and a worker's phone number only after the worker accepts.

**Architecture:** A new Spring Modulith module, `com.handymanhub.hiring`. It depends on `identity` (accounts, consent, worker lock), `catalogue` (tasks), `scoring` (evidence counts) and `audit`. Nothing depends on it except `pilot`, whose consent withdrawal calls the root API `hiring.HiringWithdrawal`. The frontend adds an employer area, a worker jobs screen and an employer form on the admin onboarding page.

**Tech Stack:** Java 17, Spring Boot 3.3.6, Spring Modulith, MySQL 8.4/H2, Flyway; Next.js 16 static export, next-intl (hi/en), Vitest, Playwright.

**Spec:** `docs/superpowers/specs/2026-12-30-employer-basics-design.md`. Its parent is `docs/superpowers/specs/2026-12-24-hunarsetu-platform-design.md` (§2, §8 Phase 5).

## Global Constraints
- **Never shown, never used:** the experimental score, a level, or `TradeCompetency`. No employer DTO, sort or filter may use them. Employers see counts only.
- **Pilot switch:** `app.employers.enabled`, true by default, false in `application-pilot.yml`.
  - Add it to `PilotProfileConfigTest.SWITCHES` and to the `PilotSwitchesLog` startup line, and update the runbook's expected line.
  - When off, every `/api/v1/employer/**`, `/api/v1/me/jobs/**` and `/api/v1/me/applications/**` endpoint, and `POST /api/v1/admin/employers`, answers 404.
- **Frontend flag:** `NEXT_PUBLIC_EMPLOYERS_ENABLED`, on only when exactly `"true"`. It gates the worker-home "Jobs" link.
- **Consent versions:** `app.employers.consent-versions` lists the consent versions whose text covers employer sharing. It is empty by default, so applying is refused until the owner lists one.
- **Migrations:** use the next free Flyway numbers at build time (V32 and V33 on today's main). Never edit an applied migration. Bump `FlywayOnH2IntegrationTest`'s expected count.
- **Errors:** every conflict is a 409 `ConflictException` with a stable message key, never a 500. Every unknown id, or an id belonging to someone else, is a 404.
- **Lock order:** `ConsentRegistry.lockWorker`, then hiring rows `FOR UPDATE`. An employer action locks only the one application or job row. Transactions are READ_COMMITTED.
- **Audit:**
  - Worker-actor rows (`JOB_APPLIED`, `APPLICATION_ANSWERED`, `APPLICATION_WITHDRAWN`) carry details `{}` and entityType `job_application` with entityId = the worker pseudonym. Never a job, application or employer id: the audit is append-only, and such ids would link the worker to an employer after withdrawal.
  - Employer-actor rows may carry job and application ids.
- **Consent withdrawal hard-deletes the worker's application rows.** Withdrawing a single application only sets it to WITHDRAWN.
- **Hindi first:** hi and en keys stay at parity (the existing parity test). Big tap targets on worker screens.

## Review Focus
1. **A worker withdraws consent while an employer has the applicant list open.** The next fetch no longer lists them, and the phone number is gone. Owner: T3 test `consentWithdrawalRemovesTheApplicantFromEveryEmployer`.
2. **An employer guesses another employer's job or application ids.** The answer is 404 with no data, for read and write alike. Owner: T2 `anotherEmployersJobIs404`, T3 `anotherEmployersApplicationIs404`.
3. **A malformed job post:** a task from another trade, the same task twice, `minItems` below 1 or above 50, or no tasks. Each answers 400 and nothing is saved. Owner: T2 `invalidJobPostsAre400AndSaveNothing`.
4. **A double tap on Apply, or two applies at once.** Exactly one application exists, both answer 200 or 201, and nothing answers 500. Owner: T3 `twoAppliesAtOnceMakeOneApplication`.
5. **The employer closes the job while a worker is applying.** Either the apply wins and the job closes after it, or the apply gets 409 `jobClosed`. Never an application on a job that was already closed. Owner: T3 `applyRacingCloseNeverLandsOnAClosedJob`.

---

### Task 1: Employer accounts

**Files:**
- Modify: `src/main/java/com/handymanhub/identity/User.java` (add `EMPLOYER` to `Role`)
- Create: `src/main/resources/db/migration/V32__add_employer_profiles.sql`
- Create: `identity/model/EmployerProfile.java`, `identity/repository/EmployerProfileRepository.java`, `identity/EmployerRef.java`
- Modify:
  - `identity/ProfileDirectory.java`, `identity/ProfileProvisioning.java`
  - `identity/service/OnboardingService.java`, `identity/controller/AdminOnboardingController.java`
  - `identity/service/PinLoginService.java` (add EMPLOYER to the PIN roles)
  - `identity/security/SecurityConfig.java` (`/api/v1/employer/**` → `hasRole("EMPLOYER")`)
- Create: `identity/dto/request/NewEmployerRequestDto.java`, `identity/dto/response/EmployerCreatedDto.java`
- Create: `src/main/java/com/handymanhub/shared/config/EmployersProperties.java` (`enabled`, `consentVersions`)
- Modify: `application.yml`, `application-pilot.yml`, `shared/config/PilotSwitchesLog.java`, `src/test/java/com/handymanhub/config/PilotProfileConfigTest.java`, `docs/runbook.md` (the expected startup line)
- Test: `src/test/java/com/handymanhub/integration/EmployerOnboardingIntegrationTest.java`, `FlywayOnH2IntegrationTest` (count)

**Interfaces:**
- Produces:
  - `record EmployerRef(Long employerProfileId, Long userId, String businessName, String district)`
  - `ProfileDirectory.employerByUserId(Long userId): Optional<EmployerRef>`
  - `POST /api/v1/admin/employers` with `NewEmployerRequestDto(String name, String phone, String pin, String businessName, String district)` → 201 `EmployerCreatedDto(Long userId, Long employerProfileId)`
  - `EmployersProperties.enabled()` and `EmployersProperties.consentVersions(): List<String>`
- V32: `employer_profiles(id BIGINT PK, user_id BIGINT NOT NULL UNIQUE FK users, business_name VARCHAR(120) NOT NULL, district VARCHAR(80) NOT NULL, created_at DATETIME(6) NOT NULL)`

- [ ] **Step 1: Write the failing tests** in `EmployerOnboardingIntegrationTest`:
  - `adminCreatesAnEmployerWhoLogsInWithAPin`: 201, then PIN login returns tokens with role EMPLOYER.
  - `onlyAdminsCreateEmployers`: worker 403, mentor 403.
  - `aDuplicatePhoneIs409`.
  - `anEmployerReachesOnlyEmployerEndpoints`: an EMPLOYER on `/api/v1/me/bookings` gets 403.
  - `theAuditRecordsEmployerOnboarded`: action `EMPLOYER_ONBOARDED`, entity `employer_profile`.
  - `withTheSwitchOffEmployerOnboardingIs404`: a separate test class with `app.employers.enabled=false`.
  - Also add `employersAreOff` to `PilotProfileConfigTest`, asserting `"false"` for `app.employers.enabled`.
- [ ] **Step 2: Run them and see them fail.** `sh ./mvnw -q test -Dtest='EmployerOnboarding*,PilotProfileConfigTest'` → compile errors or assertion failures naming the missing role, endpoint and switch.
- [ ] **Step 3: Implement.** `onboardEmployer(User admin, NewEmployerRequestDto)` reuses `createPinUser` exactly as `onboardMentor` does. Write V32, the entity, the directory lookup, the security matcher, the switch, its log line and the pilot value.
- [ ] **Step 4: Run** `sh ./mvnw -q clean test` → 0 failures, with `ModularityTest` and `PilotSwitchesLogTest` green.
- [ ] **Step 5: Commit:** `feat(identity): employer accounts behind app.employers.enabled`.

### Task 2: Job posts

**Files:**
- Create: `src/main/java/com/handymanhub/hiring/` with `package-info.java` (Modulith module), `model/JobPost.java`, `model/JobPostTask.java`, `model/JobStatus.java`, `repository/JobPostRepository.java`, `service/JobPostService.java`, `controller/EmployerJobController.java`, `controller/WorkerJobController.java`, `dto/…`
- Create: `src/main/resources/db/migration/V33__add_job_posts_and_applications.sql`. It holds the application table too; Task 3 uses it.
- Test: `src/test/java/com/handymanhub/integration/JobPostIntegrationTest.java`

**Interfaces:**
- Consumes:
  - `ProfileDirectory.employerByUserId` and `workerByUserId`
  - `TradeCatalogue.tradeExists` and `findTask`
  - `Competency.evidenceCounts(Long workerProfileId): List<TradeEvidenceCount>` (existing)
  - `EmployersProperties`
- V33:
  - `job_posts(id PK, employer_profile_id FK NOT NULL, trade_id FK NOT NULL, title VARCHAR(120) NOT NULL, district VARCHAR(80) NOT NULL, status VARCHAR(16) NOT NULL CHECK IN ('OPEN','CLOSED'), created_at DATETIME(6) NOT NULL, closed_at DATETIME(6) NULL)`
  - `job_post_tasks(job_post_id FK, task_id FK, min_items INT NOT NULL CHECK BETWEEN 1 AND 50, PRIMARY KEY(job_post_id, task_id))`
  - `job_applications(id PK, job_post_id FK NOT NULL, worker_profile_id FK NOT NULL, status VARCHAR(16) NOT NULL CHECK IN ('APPLIED','INTERESTED','ACCEPTED','DECLINED','WITHDRAWN'), consent_version VARCHAR(32) NOT NULL, applied_at DATETIME(6) NOT NULL, interested_at, answered_at, withdrawn_at DATETIME(6) NULL, UNIQUE uq_job_applications_job_worker (job_post_id, worker_profile_id))`
- Produces:
  - `POST /api/v1/employer/jobs` with `NewJobRequestDto(Long tradeId, String title, String district, List<JobTaskDto(Long taskId, int minItems)> tasks)` → 201 `JobDto(Long id, Long tradeId, String title, String district, String status, List<JobTaskDto> tasks, Instant createdAt, int applicantCount)`
  - `GET /api/v1/employer/jobs` → the employer's own jobs, newest first.
  - `POST /api/v1/employer/jobs/{id}/close` → 200 `JobDto`. Already closed → 200 with no change.
  - `GET /api/v1/me/jobs` (WORKER) → `List<OpenJobDto(Long id, String title, String businessName, String district, Long tradeId, List<JobTaskDto> tasks, String myApplicationStatus)>`. It lists OPEN jobs in the trades where the worker has counted, non-capped evidence. `myApplicationStatus` is null when the worker hasn't applied.

- [ ] **Step 1: Write the failing tests:**
  - `anEmployerPostsAndListsAJob`.
  - `invalidJobPostsAre400AndSaveNothing`: one case each for a task from another trade, the same task twice, `minItems` of 0, `minItems` of 51, an empty task list and an unknown trade. Then assert the job count is 0.
  - `anotherEmployersJobIs404`: close and read.
  - `closingIsIdempotent`.
  - `workersSeeOpenJobsOnlyInTradesWhereTheyHaveEvidence`: no evidence → empty; capped trade → empty; closed job → absent.
  - `theAuditRecordsJobPostedAndClosed`.
  - `withTheSwitchOffJobEndpointsAre404`.
- [ ] **Step 2: Run them and see them fail** (`-Dtest='JobPost*'`): compile errors, then 404s.
- [ ] **Step 3: Implement** `JobPostService`. Close reads the job with `findByIdForUpdate`, so Task 3's apply can serialise against it.
- [ ] **Step 4: Run** `sh ./mvnw -q clean test` → 0 failures; `ModularityTest` shows hiring → identity, catalogue, scoring, audit only.
- [ ] **Step 5: Commit:** `feat(hiring): employers post and close jobs; workers see open jobs in their trades`.

### Task 3: Applications, interest, answers and withdrawal

**Files:**
- Create: `hiring/model/JobApplication.java`, `hiring/model/ApplicationStatus.java`, `hiring/repository/JobApplicationRepository.java`, `hiring/service/ApplicationService.java`, `hiring/HiringWithdrawal.java` (root API), `hiring/controller/…`
- Modify:
  - `identity/ConsentRegistry.java` (add `activeVersion`)
  - `scoring/Competency.java`, and create `scoring/TaskEvidenceCount.java`
  - `pilot/service/ConsentWithdrawalService.java`
- Test: `src/test/java/com/handymanhub/integration/JobApplicationIntegrationTest.java`; add to `ConsentWithdrawalIntegrationTest`.

**Interfaces:**
- Produces:
  - `ConsentRegistry.activeVersion(Long workerUserId): Optional<String>` (read-only)
  - `record TaskEvidenceCount(Long tradeId, Long taskId, int items, boolean safetyCapped)` and `Competency.taskEvidenceCounts(Long workerProfileId): List<TaskEvidenceCount>`. A task's items are its counted terms, from the same `scored(...)` data as `evidenceCounts`, so the two agree.
  - `HiringWithdrawal.withdrawAllOf(Long workerProfileId): int`, with `Propagation.MANDATORY`. It hard-deletes the worker's applications and returns the count.
  - `POST /api/v1/me/jobs/{jobId}/apply` with `{ "consentToShare": true }` → 201 `ApplicationDto(Long id, Long jobId, String status)`. A repeat for an open application → 200 with the same id. Re-applying after WITHDRAWN or DECLINED reopens it to APPLIED, with a new `applied_at`.
  - `POST /api/v1/me/applications/{id}/withdraw` → 200
  - `POST /api/v1/me/applications/{id}/answer` with `{ "accept": boolean }` → 200
  - `GET /api/v1/employer/jobs/{id}/applicants` → `List<ApplicantDto(Long applicationId, String workerName, String status, List<ApplicantTaskDto(Long taskId, int items, int minItems, boolean meets)> tasks, int mentors, boolean meetsAll, String phone)>`
    - `phone` is non-null only when the status is ACCEPTED.
    - The list shows APPLIED, INTERESTED and ACCEPTED only; for a CLOSED job, ACCEPTED only.
    - An applicant whose job trade is now safety-capped is not listed.
    - Order: `meetsAll` first, then `applied_at` ascending. Never by score.
  - `POST /api/v1/employer/applications/{id}/interest` → 200
- **Rules, checked in this order on apply:**

  | Check | On failure |
  |---|---|
  | The switch is on | 404 |
  | `consentToShare == true` | 400 |
  | `lockWorker`, then the worker has active consent | 409 `consentNeeded` |
  | `activeVersion` is in `consentVersions` | 409 `consentDoesNotCoverEmployers` |
  | Read the job `FOR SHARE`; it exists | 404 |
  | The job is OPEN | 409 `jobClosed` |
  | The worker's job trade is not safety-capped | 409 `tradeSafetyCapped` |
  | Insert; a duplicate-key race is re-read and answered as a repeat | — |

- **Other moves:**
  - Interest: own job's application (404 otherwise), only APPLIED → INTERESTED (409 `wrongStatus`), row `FOR UPDATE`.
  - Answer: `lockWorker`, then the row; only INTERESTED → ACCEPTED or DECLINED.
  - Withdraw: `lockWorker`, then the row; from APPLIED, INTERESTED or ACCEPTED → WITHDRAWN.

- [ ] **Step 1: Write the failing tests:**
  - `aWorkerAppliesAndTheEmployerSeesCountsNotScores`: assert the JSON has no `score`, `level` or `vci` field anywhere.
  - `meetsIsComputedPerTask`.
  - `thePhoneIsHiddenUntilTheWorkerAccepts`.
  - `declinedAndWithdrawnApplicantsAreNotListed`.
  - `anotherEmployersApplicationIs404`.
  - `applyWithoutConsentToShareIs400`.
  - `aConsentVersionNotListedIs409`.
  - `aClosedJobIs409`.
  - `aCappedTradeIs409AndAnApplicantWhoBecomesCappedIsHidden`.
  - `twoAppliesAtOnceMakeOneApplication`: two real threads, both 2xx, one row.
  - `applyRacingCloseNeverLandsOnAClosedJob`: hold the job lock in one transaction, start an apply, close, commit. Assert the apply is 409 `jobClosed`.
  - `reapplyingAfterWithdrawingReopens`.
  - `wrongStatusMovesAre409`.
  - `workerAuditRowsCarryNoJobOrApplicationIds`: scan `audit_events.details_json` and `entity_id` for the job and application ids.
  - In `ConsentWithdrawalIntegrationTest`, `consentWithdrawalRemovesTheApplicantFromEveryEmployer`: rows deleted; the applicants list is empty for both employers.
- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Implement.** Map the duplicate-key violation only for `uq_job_applications_job_worker`, by constraint name. Call `HiringWithdrawal.withdrawAllOf` from `ConsentWithdrawalService.withdraw`, after the worker lock, and add the count to the `CONSENT_WITHDRAWN` details.
- [ ] **Step 4: Run** `sh ./mvnw -q clean test` → 0 failures.
- [ ] **Step 5: Commit:** `feat(hiring): applications with consent per application; phone shown only after acceptance`.

### Task 4: Screens, end-to-end test and docs

**Files:**
- Modify:
  - `frontend/src/lib/api/types.ts` (add `"EMPLOYER"` to `Role`, plus the DTOs)
  - `frontend/src/lib/services.tsx` (`EMPLOYER: "/employer/"`)
  - `frontend/src/app/admin/onboard/page.tsx` (an employer form)
  - `frontend/src/app/worker/page.tsx` (the Jobs link behind the flag)
  - `frontend/src/i18n/messages/hi.json` and `en.json`
- Create:
  - `frontend/src/app/employer/page.tsx` (jobs list plus a new-job form: trade, then that trade's tasks with minimums)
  - `frontend/src/app/employer/job/page.tsx` (`?id=` via `useSearchParams`, as `app/mentor/review/page.tsx` does: applicants, a "Mark interest" button, the phone once accepted)
  - `frontend/src/app/worker/jobs/page.tsx` (open jobs, Apply with a consent tick, answer interest, withdraw)
  - `frontend/src/lib/employersEnabled.ts`
  - their `*.test.tsx`
  - `frontend/e2e/employer.spec.ts`
- Modify: `frontend/playwright.config.ts` (`NEXT_PUBLIC_EMPLOYERS_ENABLED: "true"`), `scripts/e2e-stack.sh` (`APP_EMPLOYERS_CONSENT_VERSIONS` set to the seeded consent version), `README.md`, `docs/runbook.md`

**Interfaces:**
- Consumes: Task 1 to Task 3 endpoints, exactly as named there.
- Copy:
  - The consent tick (en) reads "Share my evidence counts with {businessName} for this job".
  - The applicant row never shows a score.
  - Every employer page carries "Counts of mentor-assessed work. Not a certification."
- The worker jobs screen is online-only: when offline, it shows the existing offline message and disables the buttons.

- [ ] **Step 1: Write the failing unit tests:**
  - the worker Apply button is disabled until the tick;
  - the phone shows only for ACCEPTED;
  - the Jobs link is hidden unless the flag is exactly `"true"`;
  - the employer form refuses `minItems` outside 1–50;
  - hi/en parity.
- [ ] **Step 2: Run** `npm test` → the new tests fail.
- [ ] **Step 3: Implement the screens.**
- [ ] **Step 4: Write the e2e test** `employerHiresAWorker`:
  1. The admin creates an employer.
  2. The employer posts a job for the seeded worker's trade.
  3. The worker applies with the tick.
  4. The employer marks interest.
  5. The worker accepts.
  6. The employer sees the phone.
- [ ] **Step 5: Run** `npm run lint && npx tsc --noEmit && npm test && npm run build` → exit 0. Playwright runs in CI.
- [ ] **Step 6: Docs.**
  - Runbook section "Employers": turning it on; listing a consent version in `APP_EMPLOYERS_CONSENT_VERSIONS` only after ethics approves text naming per-task counts and phone sharing; what withdrawal does.
  - README: endpoints and known gaps. An employer who saw a phone number can keep it after the worker withdraws; the consent text must say so.
- [ ] **Step 7: Commit:** `feat(frontend): employer area and worker jobs screen; docs`.

## Builder's calls already made (owner may change)
- **Which jobs a worker sees:** only jobs in trades where they have counted, non-capped evidence. A worker with no evidence in a trade could meet no minimum anyway.
- **Phone reveal:** on acceptance, with no admin in the middle.
- **A safety-capped worker** can't apply in that trade, and is hidden from employers if their trade becomes capped later.
- **Consent withdrawal deletes applications** rather than anonymising them, so no row links a withdrawn worker to an employer.
