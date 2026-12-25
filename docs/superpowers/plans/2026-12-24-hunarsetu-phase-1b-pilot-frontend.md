# HunarSetu Phase 1B (Pilot Frontend) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give the pilot's four roles a working app on top of the Phase 1A backend:
- **Workers:** a Hindi-first phone app that keeps evidence safe while offline.
- **Mentors:** a review queue and assisted capture.
- **Assessors:** a screen for blinded practical tests.
- **Coordinator:** admin screens.

With those in place, the Phase 1 exit check (spec §8: a one-week trial with 2 mentors and 5 volunteer workers, with no evidence lost or duplicated) can run.

**Architecture:**
- **App shape:** a new Next.js 16 app in `frontend/`, replacing the broken submodule pointer. It's built as a static export: plain HTML, JS and CSS with no Next server, served by Vercel's CDN, and it talks to the Spring backend over CORS.
- **Offline:**
  - A hand-written service worker precaches the app shell, so the app opens with no signal.
  - Captured evidence goes into an IndexedDB **outbox**: a queue that survives app restarts.
  - The open page drains the outbox step by step through the idempotent 1A endpoints, using the client-generated UUID.
- **Backend:** four small tasks close the 1A gaps that would break an offline client or that the screens need. These are errors that would make the outbox retry forever, 15-minute tokens, rubrics, and list endpoints.

**Tech Stack:**
- **Frontend:** Next.js 16.5.3 (App Router, `output: 'export'`), React 19, TypeScript 6.0 (`~6.0.3`; `eslint-config-next` 16.5.3 requires `<6.1`), next-intl 4.17, `idb` 8.
- **Frontend tests:** Vitest 5 with `fake-indexeddb` 6 and jsdom, Playwright 1.66.
- **Backend:** unchanged from 1A (Java 17, Spring Boot 3.3.6).
- **E2E object storage:** moto 5.2.7 standing in for S3.

**Spec:** `docs/superpowers/specs/2026-12-24-hunarsetu-platform-design.md`, sections 2, 5.1–5.4, 7.1–7.4 and 8. Phase 1A is merged (`main` at `31e88a1`). Its deferred list ("Before Phase 1B ships") is in `docs/superpowers/plans/2026-12-24-hunarsetu-phase-1a-decision-log.md` and the PR #3 body.

**Not in this plan:**
- **Customer screens** (search, booking, reviews). The old frontend's code can't be recovered: `frontend` was a submodule pointer to commit `0b901db`, which exists in no reachable repository, and there's no `.gitmodules`. The owner chose a fresh app. Customer screens return in Phase 3, and the customer API is unchanged until then.
- **Mentor revisions** of their own assessment (`supersedesId`). The backend supports them, but there is no screen yet.
- **Failed-upload reporting to the coordinator** (spec 7.3 weekly report). A failed item is visible only on the phone that holds it, because the server never received it. The coordinator learns about it from the worker; a server-side report would need the phone to send failure reports, which is a later change.
- Voice notes, video, SMS OTP, the passport (Phase 4), and bias correction (Phase 2).
- **Owner work:**
  - Creating the Vercel project with root directory `frontend/`.
  - The R2 CORS rule.
  - The ethics answer.
  - Final consent wording.
  - Recruiting mentors.

  The runbook (Task 16) covers the technical steps.

## Global Constraints

- **Backend:**
  - Java 17, Spring Boot 3.3.6. No new backend dependency.
  - No migration unless a task names one (none do; Flyway stays at 24).
  - Every 1A Global Constraint still binds backend tasks: error JSON shape, `PilotFixtures` unique test data, MockMvc + real-HTTP endpoint tests, the injected `Clock`.
- **Frontend dependencies:**
  - Runtime deps are exactly `next`, `react`, `react-dom`, `next-intl` and `idb`.
  - Dev deps add `typescript`, `eslint`, `eslint-config-next`, `vitest`, `jsdom`, `fake-indexeddb`, `@testing-library/react` and `@playwright/test`.
  - Anything else needs a ledger ruling.
  - No CSS framework, no UI kit, no web fonts (system fonts render Devanagari on Android).
- **Static export:**
  - `next.config.ts` sets `output: 'export'` and `trailingSlash: true`.
  - There are no dynamic route segments: ids travel in query strings (`/mentor/review/?id=…`).
  - No Next server features: route handlers, server actions, middleware, `next/image` optimisation.
- **Backend URL:** comes only from `NEXT_PUBLIC_API_BASE_URL` (no trailing slash), defaulting to `http://localhost:8081`.
- **Language:**
  - Hindi (`hi`) is the default locale and English (`en`) the alternative.
  - Every user-visible string is a message key present in **both** `frontend/src/i18n/messages/hi.json` and `en.json`. A unit test enforces key parity.
  - The worker routes use no English-only text.
- **Tokens and photos:**
  - **Tokens:** the access token lives only in memory. The refresh token lives only in IndexedDB (`hunarsetu` database, `session` store). Neither is ever placed in `localStorage`, cookies or a URL.
  - **Photos:** compressed in the browser to at most 1600 px on the long side, JPEG quality 0.7 (spec 5.1), `image/jpeg`.
  - **Photo limits:** at most 4 per item, and each must be ≤ 2,097,152 bytes after compression. These are the backend's 1A limits.
- **JS budget** (spec 5.1): the JavaScript transferred on the first load of `/login/` and of `/worker/` totals ≤ 307,200 bytes **compressed** (Ruling in "Calls", below). A Playwright test enforces it (Task 11).
- **Score display:**
  - Every place a score or level appears shows the experimental label, message key `score.experimental`: hi "प्रयोगात्मक — यह प्रमाणपत्र नहीं है", en "Experimental — not a certification" (spec §1 anti-goal).
  - A level is shown only when the API says `levelShown`/a level other than `NOT_ENOUGH_EVIDENCE`.
- **Accessibility floor:**
  - Every action is a `<button>` or `<a>`, with an icon **and** text.
  - Tap targets are ≥ 48 × 48 CSS px.
  - Body text is ≥ 18 px on worker routes.
- **Frontend tests:**
  - Unit tests live next to the code as `*.test.ts(x)` and run with `npm test` (Vitest).
  - E2E tests live in `frontend/e2e/*.spec.ts` and run with `npm run e2e` against the real backend (Task 7's harness). They create their own users, trades and phone numbers with unique values, the same rule as `PilotFixtures`.
- **Commits:** one task produces one or more commits. Frontend commit messages start `frontend:`; backend ones follow the 1A style (`feat:`, `fix:`).

## Review Focus

1. **The presigned upload URL expires while the phone is offline or slow.** S3 answers the photo `PUT` with **403**, which is not the API's 403. Expected: the outbox asks for a fresh URL (same `mediaId`) and retries. The item must not be marked permanently failed. Test: Task 8, `expiredUploadUrlGetsAFreshOneAndRetries`.
2. **A shared phone: worker A logs out with items still queued, and worker B logs in.** Expected: B never sends A's items, and A's items resume when A logs back in. Logout warns when items are pending. Tests: Task 8 `itemsOnlyDrainForTheirOwner`, Task 10 `logoutWarnsAboutUnsentItems`.
3. **The app is killed mid-drain.** This covers a photo upload, a draft saved before submit, or a token refresh. Expected: on the next start the item resumes from its recorded stage. Redoing a finished step is harmless, and the server ends with one evidence row. Tests: Task 8 `resumesFromEveryStageAfterACrash`, Task 11 e2e `offlineCaptureSyncsExactlyOnce`.
4. **Two refreshes race.** Several requests hit 401 at once after the access token expires. Expected: exactly one `POST /auth/refresh`, because refresh tokens rotate and a second refresh with the old one would fail and log the worker out. Test: Task 6, `concurrent401sShareOneRefresh`.
5. **The admin's two-step worker onboarding fails at step two** (the listing is created, then the account fails, for example on a duplicate phone). Expected: fixing the form and resubmitting reuses the listing already created instead of making a second public listing. Test: Task 13, `onboardingRetryReusesTheListing`.

## Calls this plan makes (for the owner to check)

- **Fresh app, same repo.** This is the owner's decision (2026-12-24). The broken gitlink is replaced by a real `frontend/` folder, and Vercel builds it with root directory `frontend/`. That should also end the red Vercel status on every commit. Inferred, not verified: the Vercel logs are only visible to the owner.
- **Static export instead of a Next server.**
  - Why: the PWA must open offline, and plain files are what a service worker can cache reliably.
  - Benefits: there's no server to secure, and Vercel serves it from its CDN.
  - Cost: ids go in query strings, not path segments.
- **Hand-written service worker instead of `next-pwa`** (the spec named `next-pwa`).
  - `next-pwa` was last published in 2022 and doesn't support the App Router.
  - Serwist, its successor, integrates through bundler plugins or route handlers that don't fit a static export cleanly.
  - The worker needed here is small: precache the built files, serve cached pages offline, never cache API calls. About 80 lines plus a build script, all of it readable.
  - Cost if wrong: switching to Serwist later is a contained change.
- **The outbox is drained by the open page, not by Background Sync.**
  - When: on app start, on the browser's `online` event, and every 30 s while items are pending.
  - Why: Background Sync is not in Firefox or iOS Safari, and workers open the app to see their results anyway.
  - Cost: an item queued and then left with the app closed waits until the app is next opened.
- **Refresh token in IndexedDB, access token in memory.** The outbox must be able to resume after a restart, so something long-lived has to persist.
  - **Cookies:** an httpOnly cookie would need first-party cookies across the Vercel and Railway domains, which browsers are phasing out.
  - **The risk:** an XSS bug could read the token.
  - **Mitigations:** a strict `Content-Security-Policy` meta tag, no third-party scripts, and a 7-day refresh lifetime (1A). Logout revokes it server-side.
- **Access token cut to 15 minutes** (spec 7.1), now that the client refreshes. Withdrawn users are also rejected by `JwtFilter` immediately, which closes 1A Ruling T's gap.
- **CORS** is restricted to the origins in `APP_CORS_ALLOWED_ORIGINS`, replacing 1A's `*` with credentials.
- **JS budget counts compressed bytes:** 300 KB means the gzip/brotli bytes actually transferred, since that's what costs time on 3G. Counted raw, React alone would use half of it.
- **Rubric checklist = one tick-box per rubric item**, sent as `rubricScores: {"<itemId>": true|false}`. The spec says "checklist"; per-item 1–5 scores can come later if the mentors want them.
- **New read endpoints** (Task 4):
  - `GET /api/v1/me/profile`: gives a worker's preferred language and a mentor's trade.
  - `GET /api/v1/pilot/workers`: the worker picker for admin, assessor and mentor. Minimal fields, no scores.
  - `GET /api/v1/admin/mentors`: the supervisor picker.
- **Device time out of range is stored as null, not rejected.** A phone whose clock reset to 1970 or jumped centuries ahead must not lose its evidence. Device time is display-only (1A), and the null is deterministic, so retries still compare equal.
- **Assessor and admin screens are online-only.** Only capture (worker and assisted) goes through the outbox.
- **Customers who log in** see a notice that the customer app returns later. There is no customer UI until Phase 3.

---

## File structure

```
src/main/java/com/handymanhub/…                (Tasks 1–4, backend; files named per task)
frontend/
  package.json  next.config.ts  tsconfig.json  eslint.config.mjs
  vitest.config.ts  playwright.config.ts  .env.example
  public/manifest.webmanifest  public/icons/icon-192.png  public/icons/icon-512.png
  scripts/build-sw.mjs                 build step: writes out/sw.js with the precache list
  src/sw/sw.template.js                the service worker source
  src/app/layout.tsx  src/app/page.tsx  src/app/globals.css
  src/app/login/page.tsx
  src/app/worker/page.tsx  src/app/worker/capture/page.tsx
  src/app/mentor/page.tsx  src/app/mentor/review/page.tsx  src/app/mentor/capture/page.tsx
  src/app/assessor/page.tsx
  src/app/admin/page.tsx  src/app/admin/onboard/page.tsx  src/app/admin/workers/page.tsx
  src/app/admin/catalogue/page.tsx  src/app/admin/export/page.tsx  src/app/admin/competency/page.tsx
  src/i18n/messages/hi.json  src/i18n/messages/en.json  src/i18n/I18nProvider.tsx
  src/lib/db.ts                        opens IndexedDB `hunarsetu` v1: stores session, outbox, photos
  src/lib/api/types.ts                 TypeScript mirrors of the backend DTOs used
  src/lib/api/errors.ts                ApiError + classify()
  src/lib/api/client.ts                ApiClient: auth header, single-flight refresh
  src/lib/session/session.ts           SessionStore
  src/lib/outbox/outbox.ts             Outbox: enqueue, drain, state machine
  src/lib/photos/compress.ts           compressPhoto()
  src/lib/services.tsx                 ServicesProvider + useServices(): one ApiClient, SessionStore, Outbox per app
  src/components/RequireRole.tsx  src/components/AppHeader.tsx
  src/components/ExperimentalLabel.tsx  src/components/CaptureFlow.tsx  src/components/OutboxStatus.tsx
  e2e/fixtures.ts                      seeds users/trades through the real API
  e2e/*.spec.ts
scripts/e2e-stack.sh                   local: MySQL + moto + backend jar + static frontend
```

---

### Task 1: Backend errors an offline client can act on

**Why:** the outbox treats 5xx as "try again later". Today four client mistakes return 500, so the outbox would retry them forever (1A deferred list).

**Files:**
- Modify: the class annotated `@RestControllerAdvice` (`GlobalExceptionHandler`, in `shared`), `src/main/java/com/handymanhub/evidence/service/EvidenceService.java`
- Test: `src/test/java/com/handymanhub/integration/OutboxSafeErrorsIntegrationTest.java`

**Interfaces:**
- Produces:
  - 400 for `MissingServletRequestParameterException`.
  - 405 with an `Allow` header for `HttpRequestMethodNotSupportedException`.
  - 415 for `HttpMediaTypeNotSupportedException`.
  - All three use the existing error JSON shape.
  - `PUT /evidence/{id}` on a `WITHDRAWN` item answers 409 with message `Evidence was withdrawn`.

- [ ] **Step 1: Write the failing tests** in `OutboxSafeErrorsIntegrationTest` (MockMvc + one `TestRestTemplate` assertion, fixtures from `PilotFixtures`):
  - `missingRequiredParameterIs400`: call an endpoint that declares a required `@RequestParam`, without it. Pick one with `grep -rn '@RequestParam' src/main/java`, excluding those marked `required = false`. Assert 400 and `$.status == 400`.
  - `wrongMethodIs405`: `PATCH /api/v1/evidence/{id}` as a worker. Assert 405 and that the `Allow` header contains `PUT`.
  - `wrongContentTypeIs415`: `PUT /api/v1/evidence/{id}` as a worker with `Content-Type: text/plain`. Assert 415.
  - `deviceTimeOutsideTheColumnRangeIsStoredAsNull`: PUT with `"deviceCapturedAt":"+10000-01-01T00:00:00Z"`, and separately with `"1969-12-31T23:59:59Z"`. Each returns 201 with `deviceCapturedAt == null`. Repeating the same PUT returns 200 (still idempotent).
  - `retryOfAWithdrawnItemSaysWithdrawn`: create a draft, withdraw the worker's consent through `ConsentWithdrawalService`, then PUT the same body again. Assert 409 with `$.message == "Evidence was withdrawn"`.
- [ ] **Step 2: Run** `sh ./mvnw -q test -Dtest=OutboxSafeErrorsIntegrationTest`. Expected: all five FAIL. The first three return 500, and the device-time and withdrawn cases fail as described in the 1A deferred list.
- [ ] **Step 3: Implement.**
  - **Exception handlers:** three `@ExceptionHandler` methods placed before the catch-all `Exception` handler.
  - **Device time:** in `EvidenceService.put`, normalise `deviceCapturedAt` to `null` when it's before `1970-01-01T00:00:00Z` or after `9999-12-31T23:59:59.999999Z`, before the existing `micros(...)` step.
  - **Withdrawn retry:** in `repeatOf`, check `existing.getStatus() == WITHDRAWN` **first** and throw `ConflictException("Evidence was withdrawn")`.
- [ ] **Step 4: Run** the test class, then the whole suite with `sh ./mvnw -q test`. Expected: all pass.
- [ ] **Step 5: Commit:** `fix: return 400/405/415 and a withdrawn 409 instead of 500s an offline client would retry`

### Task 2: 15-minute access tokens, withdrawn users rejected at once, and CORS from config

**Files:**
- Modify: `src/main/resources/application.yml`, `src/main/java/com/handymanhub/identity/security/JwtFilter.java`, `src/main/java/com/handymanhub/shared/config/CorsConfig.java`, `README.md` (the "Known limitations" bullet about 24 h tokens), `docs/runbook.md`
- Test: `src/test/java/com/handymanhub/integration/TokenLifetimeAndCorsIntegrationTest.java`

**Interfaces:**
- Produces:
  - `jwt.expiration` defaults to `900000` (15 min).
  - A new property `app.cors.allowed-origins: ${APP_CORS_ALLOWED_ORIGINS:http://localhost:3000}`, comma-separated, exact origins.
  - `JwtFilter` authenticates no user whose `withdrawnAt` is set.

- [ ] **Step 1: Write the failing tests:**
  - `accessTokenLastsFifteenMinutes`: decode a PIN-login token's `exp − iat` and assert `900` seconds. Read the claims with the project's `JwtUtil`. Use the default config, not `application-test.yml` overrides: if the test profile sets `jwt.expiration`, assert on the main `application.yml` default by loading it with `YamlPropertiesFactoryBean`.
  - `withdrawnUserTokenIsRefusedImmediately`: a worker logs in, the admin withdraws their consent, and the **same access token** gets 401 on `GET /api/v1/me/evidence`.
  - `corsAllowsTheConfiguredOriginOnly`: a preflight `OPTIONS /api/v1/auth/pin-login` with `Origin: http://localhost:3000` gets `Access-Control-Allow-Origin: http://localhost:3000`. `Origin: https://evil.example` gets no such header and a 403.
- [ ] **Step 2: Run** the class. Expected: FAIL on 86400 s, 200 for the withdrawn token, and `*` echoing any origin.
- [ ] **Step 3: Implement.**
  - **CORS:** `CorsConfig` reads `app.cors.allowed-origins` with `@Value`, splits on commas, trims, and calls `config.setAllowedOrigins(list)`. Remove `addAllowedOriginPattern("*")`, and keep `allowCredentials(false)`: tokens are bearer headers, not cookies.
  - **Withdrawn users:** `JwtFilter` skips authentication when `user.getWithdrawnAt() != null`.
  - **Docs:** the README limitation bullet changes to say tokens last 15 minutes and withdrawal is effective immediately. The runbook gains `APP_CORS_ALLOWED_ORIGINS` and `JWT_EXPIRATION` in its environment table.
- [ ] **Step 4: Run** the class, then the full suite. Some existing tests may assume 24 h. Fix those by asserting on the token they were given, never by lengthening the token.
- [ ] **Step 5: Commit:** `feat: 15-minute access tokens, refuse withdrawn users at once, CORS from config`

### Task 3: Rubrics readable and preserved, scores marked experimental

**Files:**
- Modify: `catalogue/dto/TaskResponseDto.java`, `catalogue/service/CatalogueAdminService.java` (or the class whose `updateTask` handles `PUT /admin/tasks/{id}`), `scoring/dto/SkillCardDto.java`, `scoring/service/SkillCardService.java`, `README.md` endpoint notes
- Test: extend `CatalogueAdminIntegrationTest` (or the 1A T15 test class) and the 1A skill-card test class

**Interfaces:**
- Produces:
  - `TaskResponseDto(Long id, String code, String nameEn, String nameHi, Integer difficulty, Boolean safetyCritical, String nosCode, String rubricJson)`. The new last field is returned by the public `GET /trades/{code}/tasks`.
  - `PUT /admin/tasks/{id}` with `rubricJson` absent (null) keeps the stored rubric. An explicit `"[]"` clears it.
  - `SkillCardDto(String formulaVersion, boolean experimental, List<Trade> trades)` with `experimental == true` on both `/me/skill-card` and `/workers/{id}/competency`.

- [ ] **Step 1: Write the failing tests:**
  - `taskListIncludesTheRubric`
  - `putWithoutRubricKeepsIt`
  - `putWithEmptyRubricClearsIt`
  - `skillCardIsMarkedExperimental` (`$.experimental == true`), and the same for the competency endpoint
- [ ] **Step 2: Run** them. Expected: FAIL.
- [ ] **Step 3: Implement** the three changes. Rubric format stays 1A's: a JSON array of `{"id","textEn","textHi"}`.
- [ ] **Step 4: Run** the affected classes and the full suite. Expected: pass. The 1A golden file `scoring/golden-vci2.json` must not change; the flag is outside the computed terms.
- [ ] **Step 5: Commit:** `feat: return and preserve task rubrics; mark scores experimental`

### Task 4: Read endpoints the screens need

**Files:**
- Create: `identity/controller/ProfileController.java`, `identity/dto/response/MyProfileDto.java`, `identity/dto/response/PilotWorkerDto.java`, `identity/dto/response/MentorSummaryDto.java`
- Modify: `identity/ProfileDirectory.java` (add list queries), `identity/security/SecurityConfig.java`, `README.md` endpoint table
- Test: `src/test/java/com/handymanhub/integration/ProfileEndpointsIntegrationTest.java`

**Interfaces:**
- **`GET /api/v1/me/profile`:** any authenticated user. Returns `MyProfileDto(Long userId, String role, String name, Long workerProfileId, String preferredLanguage, String district, Long mentorProfileId, Long tradeId)`. Fields not belonging to the caller's role are null.
- **`GET /api/v1/pilot/workers`:** ADMIN, ASSESSOR or MENTOR.
  - Returns `List<PilotWorkerDto(Long workerProfileId, Long userId, Long workerListingId, String name, String district, Long supervisingMentorProfileId)>`, non-withdrawn workers only, ordered by name.
  - No phone, no scores.
- **`GET /api/v1/admin/mentors`:** ADMIN. Returns `List<MentorSummaryDto(Long mentorProfileId, Long userId, String name, Long tradeId)>`, ordered by name.
- **Security rules:** add them **before** the public `GET /api/v1/workers/**` rule and the generic `/api/v1/pilot/practical-tests` rules:
  - `/api/v1/me/profile` → `authenticated()`.
  - `GET /api/v1/pilot/workers` → `hasAnyRole("ADMIN","ASSESSOR","MENTOR")`.

- [ ] **Step 1: Write the failing tests:**
  - `workerProfileHasLanguageAndDistrict`
  - `mentorProfileHasTrade`
  - `adminProfileHasOnlyIdentity`
  - `pilotWorkersExcludesWithdrawnAndHasNoPhone` (assert the JSON has no `phone` key anywhere)
  - `workerAndCustomerCannotListPilotWorkers` (403)
  - `anonymousGets401` on all three
  - `onlyAdminListsMentors`
  - one real-HTTP assertion on `/me/profile`
- [ ] **Step 2: Run.** Expected: FAIL (404s).
- [ ] **Step 3: Implement.** `ProfileDirectory` gains `List<WorkerRef> activeWorkers()` and `List<MentorRef> mentors()`. Names come from `UserDirectory`. Keep identity's module boundary: no new cross-module JPA relations.
- [ ] **Step 4: Run** the class, `ModularityTest` and the full suite. Expected: pass.
- [ ] **Step 5: Commit:** `feat: profile and pilot list endpoints for the frontend`

### Task 5: Frontend scaffold, i18n and CI

**Files:**
- Delete: the `frontend` gitlink (`git rm --cached frontend`)
- Create: everything under `frontend/` listed for this task in File structure (`package.json`, configs, `layout.tsx`, `page.tsx`, `globals.css`, `i18n/*`, `.env.example`), plus `.github/workflows/ci.yml` job `frontend`
- Modify: root `.gitignore` (`frontend/node_modules/`, `frontend/.next/`, `frontend/out/`, `frontend/test-results/`, `frontend/playwright-report/`), README "Project structure" (drop "Git submodule")

**Interfaces:**
- **npm scripts:**
  - `dev` = `next dev -p 3000`
  - `build` = `next build && node scripts/build-sw.mjs` (`build-sw.mjs` lands in Task 11; until then `build` = `next build`)
  - `lint` = `eslint .`
  - `typecheck` = `tsc --noEmit`
  - `test` = `vitest run`
  - `e2e` = `playwright test`
- **`I18nProvider`:**
  - `I18nProvider({children})`: a client component wrapping `NextIntlClientProvider`.
  - The locale comes from `localStorage['hunarsetu.locale']` (`'hi' | 'en'`, default `'hi'`).
  - Exposes `useLocale(): {locale, setLocale(l)}`.
  - Sets `document.documentElement.lang`.
- **Dependency pin:** `typescript@~6.0.3`.

- [ ] **Step 1: Scaffold.**
  - Run `npx create-next-app@16.5.3 frontend --ts --eslint --app --src-dir --no-tailwind --use-npm --import-alias "@/*" --skip-install --yes` from the repo root, after `git rm --cached frontend && rm -rf frontend`.
  - Then set `output: 'export'` and `trailingSlash: true` in `next.config.ts`, and pin the dependency set in Global Constraints.
  - `npm install`.
- [ ] **Step 2: Write the failing unit test** `src/i18n/messages.test.ts`:
  - `hiAndEnHaveTheSameKeys`: deep key sets are equal.
  - `noEmptyStrings`.
  - `experimentalLabelIsVerbatim`: `score.experimental` equals the two strings in Global Constraints.
- [ ] **Step 3: Run** `npm test`. Expected: FAIL (no message files).
- [ ] **Step 4: Implement** `hi.json`/`en.json` with the namespaces `common`, `login`, `worker`, `capture`, `outbox`, `mentor`, `assessor`, `admin` and `score`. Add each key when the task that uses it lands; this task adds `common.*`, `score.experimental` and `login.title`. Then add the `I18nProvider` and wire it in `layout.tsx` with `<html lang="hi">`.
- [ ] **Step 5: Run** `npm run lint && npm run typecheck && npm test && npm run build`. Expected: all pass, and `out/index.html` exists.
- [ ] **Step 6: Add the CI job `frontend`** to `ci.yml`:
  - `ubuntu-latest`, `actions/setup-node` with Node 22 and an npm cache on `frontend/package-lock.json`.
  - `working-directory: frontend`.
  - `npm ci`, lint, typecheck, test, build.
- [ ] **Step 7: Commit:** `frontend: fresh Next.js static-export app replacing the broken submodule pointer`

### Task 6: API client and session

**Files:**
- Create: `src/lib/db.ts`, `src/lib/api/types.ts`, `src/lib/api/errors.ts`, `src/lib/api/client.ts`, `src/lib/session/session.ts`
- Test: `src/lib/api/client.test.ts`, `src/lib/session/session.test.ts`

**Interfaces:**
- **`openDb(): Promise<IDBPDatabase>`:** database `hunarsetu`, version 1, stores:
  - `session` (key: `'current'`)
  - `outbox` (keyPath `id`, index `byOwner` on `ownerUserId`)
  - `photos` (keyPath `key` = `` `${evidenceId}/${mediaId}` ``)
- **`types.ts`:** TypeScript types for exactly the DTOs the screens use. Names are the Java record names: `AuthResponse`, `MyProfile`, `TaskResponse`, `TradeResponse`, `EvidenceDto`, `MediaUploadDto`, `QueueItemDto`, `AssessmentRequestDto`, `SkillCardDto`, `MyEvidenceDto`, `PilotWorker`, `MentorSummary`, `AssessmentBacklogDto`, `PracticalTestRequest`, `ConsentText`. Field names match the backend JSON exactly.
- **`errors.ts`:**
  - `class ApiError extends Error { status: number; body: unknown }`
  - `classify(e: unknown): 'network' | 'transient' | 'auth' | 'permanent'`
  - `network` = fetch rejected.
  - `transient` = 408, 429 or ≥ 500.
  - `auth` = 401.
  - `permanent` = any other 4xx.
- **`SessionStore`:**
  - `load(): Promise<Session | null>`
  - `save(s: Session): Promise<void>`
  - `clear(): Promise<void>`
  - `Session = { userId: number; role: Role; name: string; refreshToken: string }`
  - The access token is held in a module-level variable: `getAccessToken()`, `setAccessToken()`.
- **`ApiClient`:**
  - `new ApiClient(baseUrl: string, session: SessionStore, fetchImpl = fetch)`
  - `request<T>(method, path, body?, opts?: {auth?: boolean}): Promise<T>`
  - `pinLogin(phone, pin)`, `emailLogin(email, password)`, `logout()`
  - `onSessionLost(cb)`: fires when a refresh fails.
- **401 handling:** a 401 triggers **one shared** refresh (`POST /api/v1/auth/refresh`). The original request is retried once. If the refresh fails: `session.clear()`, fire `onSessionLost`, and throw `ApiError(401)`.

- [ ] **Step 1: Write the failing tests** (Vitest, `fake-indexeddb/auto`, a stub `fetchImpl` that records calls):
  - `attachesTheAccessToken`
  - `refreshesOnceThenRetries`
  - `concurrent401sShareOneRefresh`: three parallel requests all get 401, and exactly one refresh call happens (Review Focus 4).
  - `refreshFailureClearsTheSessionAndNotifies`
  - `refreshTokenIsStoredInIndexedDbNotLocalStorage`: after `pinLogin`, `localStorage.length === 0` and `session.load()` has the token.
  - `logoutRevokesThenClears`: `POST /auth/logout` happens and the session is cleared even if the call fails.
  - `classifyMapsStatuses`: 400, 401, 403, 404, 409, 408, 429, 500, 503 and a network rejection.
- [ ] **Step 2: Run** `npm test`. Expected: FAIL.
- [ ] **Step 3: Implement.** Single-flight refresh means holding one in-flight `Promise` and reusing it until it settles.
- [ ] **Step 4: Run** `npm test && npm run typecheck`. Expected: pass.
- [ ] **Step 5: Commit:** `frontend: API client with single-flight token refresh and IndexedDB session`

### Task 7: E2E harness, login and role routing

**Files:**
- Create: `src/lib/services.tsx`, `scripts/e2e-stack.sh`, `frontend/playwright.config.ts`, `frontend/e2e/fixtures.ts`, `frontend/e2e/login.spec.ts`, `src/app/login/page.tsx`, `src/app/page.tsx`, `src/components/RequireRole.tsx`, `src/components/AppHeader.tsx`, placeholder `src/app/{worker,mentor,assessor,admin}/page.tsx`
- Modify: `.github/workflows/ci.yml` (job `frontend-e2e`)

**Interfaces:**
- **`scripts/e2e-stack.sh up|down`:**
  - Starts MySQL 8.4 (Docker), moto 5.2.7 (`pip install "moto[server]==5.2.7"`) on `127.0.0.1:9000`, and creates bucket `hunarsetu-e2e`.
  - Starts the backend jar on 8081 with:
    - `MEDIA_STORE=s3`, `MEDIA_S3_ENDPOINT=http://127.0.0.1:9000`, `MEDIA_S3_REGION=us-east-1`, `MEDIA_S3_BUCKET=hunarsetu-e2e`
    - `MEDIA_S3_ACCESS_KEY_ID=e2e`, `MEDIA_S3_SECRET_ACCESS_KEY=e2esecret`
    - `RATE_LIMIT_MAX_REQUESTS=1000`
    - `APP_CORS_ALLOWED_ORIGINS=http://localhost:3000`
    - random 32-byte hex `JWT_SECRET`, `AUDIT_PSEUDONYM_KEY` and `PILOT_EXPORT_KEY`
    - `ADMIN_EMAIL=admin@e2e.local`, `ADMIN_PASSWORD=E2eAdmin123!`
  - Waits for `/actuator/health` and writes PIDs to `frontend/test-results/stack.pids`.
  - Gotcha from the 1B planning run: the app reads `media.store` from `MEDIA_STORE`, and the default rate limit of 5 per window blocks a scripted run.
- **Playwright config:**
  - Builds and serves `out/` with `npx serve out -l 3000` as its `webServer` (`serve` is invoked through `npx`, not a dependency).
  - Chromium only, `trace: 'off'`.
  - `NEXT_PUBLIC_API_BASE_URL=http://localhost:8081` at build.
- **`fixtures.ts`:** uses the real API as admin to create a unique trade (`E2E_<random>`), a task with a 2-item rubric, two mentors, an assessor and a worker with consent. It returns phones, PINs and ids. It's plain `fetch`, not the app.
- **`ServicesProvider({children})` / `useServices(): {api: ApiClient, session: SessionStore}`:** built once in `layout.tsx` from `NEXT_PUBLIC_API_BASE_URL`; `onSessionLost` sends the user to `/login/`. Task 8 adds `outbox` to it.
- **Routing:**
  - `/` sends to `/login/` with no session, else to the role home: WORKER `/worker/`, MENTOR `/mentor/`, ASSESSOR `/assessor/`, ADMIN `/admin/`.
  - CUSTOMER sees `common.customerLater`.
  - `RequireRole({role, children})` redirects other roles to `/`.
- **Login screen:** two tabs.
  - "Phone + PIN" is the default: a 10-digit phone and a 6-digit PIN using `inputmode="numeric"`, both validated against the backend regexes before sending.
  - "Email" is for the admin.
  - Errors show `login.invalid` for 401 and `login.tooMany` for 429.

- [ ] **Step 1: Write the failing e2e test** `login.spec.ts`:
  - `workerPinLoginLandsOnWorkerHome`
  - `mentorLandsOnMentorQueue`
  - `adminEmailLoginLandsOnAdmin`
  - `wrongPinShowsTheMessageAndStays`
  - `workerCannotOpenAdmin`: navigating to `/admin/` ends on `/worker/`.
- [ ] **Step 2: Run** `scripts/e2e-stack.sh up && (cd frontend && npm run e2e -- login.spec.ts)`. Expected: FAIL (no pages).
- [ ] **Step 3: Implement** the screens and guard. Role homes are placeholders with the header (name, language toggle, logout) until their tasks.
- [ ] **Step 4: Run** the e2e again. Expected: pass. Then `scripts/e2e-stack.sh down`.
- [ ] **Step 5: Add the CI job `frontend-e2e`:**
  - `needs: frontend`.
  - Service `mysql:8.4`, with the env the backend job uses.
  - Steps: Java 17 → `./mvnw -q -B package -DskipTests` → Python 3.12 with `pip install "moto[server]==5.2.7" boto3` → the stack script in "CI mode" (`E2E_EXTERNAL_MYSQL=1` skips Docker MySQL) → Node 22 → `npx playwright install --with-deps chromium` → `npm run e2e -- --trace off`.
- [ ] **Step 6: Commit:** `frontend: login, role routing and an end-to-end harness against the real backend`

### Task 8: The outbox

**Why:** this is the part of the pilot that most needs to be correct. Spec §8's exit check is "zero lost or duplicated evidence".

**Files:**
- Create: `src/lib/outbox/outbox.ts`
- Modify: `src/lib/services.tsx` (`useServices()` also returns `outbox: Outbox`)
- Test: `src/lib/outbox/outbox.test.ts`

**Interfaces:**
- **Item type:**
  ```ts
  type Stage = 'DRAFT_PENDING' | 'PHOTOS_PENDING' | 'SUBMIT_PENDING' | 'DONE' | 'FAILED';
  interface OutboxItem {
    id: string;                     // evidence UUID, generated once at capture (crypto.randomUUID())
    ownerUserId: number;            // who captured it; only this user's session drains it
    workerProfileId?: number;       // set for assisted capture only
    taskId: number; note?: string; deviceCapturedAt: string;   // ISO, from the phone's clock
    photos: { mediaId: string; bytes: number; uploaded: boolean }[];  // blobs live in the photos store
    stage: Stage; attempts: number; nextAttemptAt: number; lastError?: string; createdAt: number;
  }
  ```
- **`class Outbox`:**
  - `constructor(db, api: ApiClient, now = Date.now, putBytes = (url, blob, headers) => fetch(url, {method:'PUT', body: blob, headers}))`
  - `enqueue(input: {ownerUserId, workerProfileId?, taskId, note?, photos: Blob[]}): Promise<string>`. Stores the item and its blobs in **one** IndexedDB transaction and returns the id.
  - `list(ownerUserId): Promise<OutboxItem[]>`
  - `drain(ownerUserId): Promise<void>`. Processes due items of that owner one at a time, oldest first. Concurrent calls share one run.
  - `discard(id)`. Only for `FAILED` or `DONE` items: deletes the item and its blobs.
  - `subscribe(cb): () => void`
- **State machine for one item** (each step is safe to repeat; the 1A endpoints are idempotent):
  1. **`DRAFT_PENDING`:** `PUT /evidence/{id}` (201 or 200) → `PHOTOS_PENDING`.
  2. **`PHOTOS_PENDING`:** for each photo not `uploaded`:
     - `POST /evidence/{id}/media-uploads {mediaId, contentType:'image/jpeg', bytes}`.
     - Then `putBytes(uploadUrl, blob, headers)`.
     - A 2xx marks the photo `uploaded`.
     - **A non-2xx from storage (including 403 for an expired URL) is `transient`**, and the next attempt re-requests the URL (Review Focus 1).
     - All uploaded → `SUBMIT_PENDING`.
  3. **`SUBMIT_PENDING`:** `POST /evidence/{id}/submit` → `DONE`, and the item's photo blobs are deleted.
- **Errors:**
  - `network` or `transient`: `attempts++`, `nextAttemptAt = now + min(2^attempts × 5 s, 5 min)`, then stop this drain run.
  - `auth`: stop the run and leave the item untouched (the client has already fired `onSessionLost`).
  - `permanent`: `stage = 'FAILED'`, `lastError` = the server message, then go on to the next item.
- **Retention:** `DONE` items are kept for 7 days so the home screen can show "sent", then pruned on `drain`.

- [ ] **Step 1: Write the failing tests** (fake API with scripted responses, `fake-indexeddb`, fake clock):
  - `happyPathMakesExactlyTheExpectedCalls`: PUT, 2 × (reserve + bytes), then submit, in order. The item ends `DONE` and its blobs are deleted.
  - `retriedDrainAfterSuccessSendsNothing`
  - `resumesFromEveryStageAfterACrash`: for each stage, throw mid-step, build a **new** `Outbox` on the same db, drain, and assert one PUT-equivalent outcome and `DONE` (Review Focus 3).
  - `expiredUploadUrlGetsAFreshOneAndRetries`: storage answers 403, the next drain re-reserves the same `mediaId` and succeeds (Review Focus 1).
  - `serverErrorBacksOffExponentiallyCappedAtFiveMinutes`
  - `permanentErrorFailsOnlyThatItem`: the next item still drains.
  - `withdrawn409BecomesFailedWithTheMessage`
  - `authErrorStopsWithoutChangingTheItem`
  - `itemsOnlyDrainForTheirOwner` (Review Focus 2)
  - `concurrentDrainsShareOneRun`: two `drain()` calls give one PUT.
  - `enqueueIsAtomic`: if the blob write fails, no item remains.
  - `doneItemsArePrunedAfterSevenDays`
- [ ] **Step 2: Run** `npm test -- outbox`. Expected: FAIL.
- [ ] **Step 3: Implement** `outbox.ts`. Persist the stage and `photos[i].uploaded` **after** each successful step and **before** starting the next. That ordering is what makes the crash test pass.
- [ ] **Step 4: Run** `npm test && npm run typecheck`. Expected: pass.
- [ ] **Step 5: Commit:** `frontend: IndexedDB outbox that resumes every stage and never duplicates evidence`

### Task 9: Photo compression and the capture flow

**Files:**
- Create: `src/lib/photos/compress.ts`, `src/components/CaptureFlow.tsx`, `src/app/worker/capture/page.tsx`
- Test: `src/lib/photos/compress.test.ts` (the pure size maths), `frontend/e2e/capture.spec.ts`

**Interfaces:**
- **`targetSize(w, h, max = 1600): {width, height}`:** keeps the aspect ratio and never upscales.
- **`compressPhoto(file: Blob): Promise<Blob>`:**
  - `createImageBitmap(file, {imageOrientation: 'from-image'})`, then a canvas at `targetSize`, then `toBlob('image/jpeg', 0.7)`.
  - If the result is > 2,097,152 bytes, retry at qualities 0.6, 0.5 and 0.4.
  - Still too large: throw `PhotoTooLargeError`.
  - Re-encoding through a canvas drops EXIF, including GPS (spec 7.2 minimisation).
- **`CaptureFlow({ownerUserId, workerProfileId?, tasks: TaskResponse[], onDone})`:**
  1. Pick a task: large tiles grouped by trade, with `nameHi` or `nameEn` by locale.
  2. Add 1–4 photos with `<input type="file" accept="image/*" capture="environment">`. Show thumbnails, each removable.
  3. An optional note, ≤ 500 characters with a counter.
  4. Save: `outbox.enqueue(...)` and then `drain` (not awaited), then `onDone()`.
  - Saving works with no network.
  - The task list is cached in IndexedDB (`session` store, key `tasks`) whenever it's fetched online, so capture works offline after one online visit.

- [ ] **Step 1: Write the failing tests:**
  - Unit: `targetSizeKeepsRatioAndNeverUpscales` with `(4000,3000) → (1600,1200)`, `(3000,4000) → (1200,1600)` and `(800,600)` unchanged.
  - E2E `capture.spec.ts`:
    - `workerCapturesTwoPhotosAndTheServerHasOneSubmittedItem`: use a fixture JPEG 4000×3000 from `e2e/assets/`. Afterwards, as admin, check the backlog or `GET /evidence/{id}` shows `SUBMITTED` with 2 photos.
    - `uploadedPhotoIsAtMost1600px`: fetch the stored object through the mentor queue's `photoUrls` and read its dimensions.
    - `fifthPhotoIsRefused`
- [ ] **Step 2: Run.** Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `npm test` and the capture e2e (stack up). Expected: pass.
- [ ] **Step 5: Commit:** `frontend: in-browser photo compression and the capture flow`

### Task 10: Worker home

**Files:**
- Create: `src/components/OutboxStatus.tsx`, `src/components/ExperimentalLabel.tsx`
- Modify: `src/app/worker/page.tsx`, `src/components/AppHeader.tsx` (logout warning)
- Test: `frontend/e2e/worker-home.spec.ts`

**Interfaces:**
- **Layout** follows the spec 5.1 sketch, top to bottom:
  - Greeting with the worker's name.
  - **The skill card:**
    - One block per trade: name, level (message keys `score.level.<LEVEL>`), a strength bar from the best task's `nEff` against 3, and `evidenceCount`.
    - `NOT_ENOUGH_EVIDENCE` shows `score.notEnough`, and no number.
    - Then `ExperimentalLabel`.
  - The big capture button.
  - `OutboxStatus`: counts of pending, sending and failed, from `outbox.list`. Failed items show `lastError` and a discard button with a confirm.
  - "My work" from `GET /me/evidence`, newest first. Each row has the task name, a status icon and the outcome: approved with the mean rating as "4/5", or needs more or rejected with the mentors' comments.
- **Drain triggers:** on mount, on `window` `online`, and every 30 s while pending > 0.
- **Locale:** the worker's default comes from `GET /me/profile` `preferredLanguage`, applied only if the user has never toggled.
- **Logout:** with pending > 0 it asks for confirmation using `outbox.unsentWarning`. The items are kept for when this worker logs in again.

- [ ] **Step 1: Write the failing e2e tests:**
  - `freshWorkerSeesNotEnoughEvidenceAndTheExperimentalLabel`
  - `afterTwoApprovalsTheItemShowsTheMeanRating`: seed the assessments through the API as the two fixture mentors.
  - `needsMoreShowsTheMentorComment`
  - `logoutWarnsAboutUnsentItems`: go offline with `context.setOffline(true)`, capture, then log out. The warning appears (Review Focus 2).
  - `languageToggleSwitchesToEnglishAndPersists`
- [ ] **Step 2: Run.** Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the worker e2e set. Expected: pass.
- [ ] **Step 5: Commit:** `frontend: worker home with skill card, outbox status and results`

### Task 11: PWA: service worker, offline e2e and JS budget

**Files:**
- Create: `src/sw/sw.template.js`, `scripts/build-sw.mjs`, `public/manifest.webmanifest`, `public/icons/icon-192.png`, `public/icons/icon-512.png`, `frontend/e2e/offline.spec.ts`, `frontend/e2e/budget.spec.ts`
- Modify: `package.json` (`build` script), `src/app/layout.tsx` (manifest link, theme colour, SW registration, CSP meta)

**Interfaces:**
- **`build-sw.mjs`:**
  - Lists every file under `out/` except `sw.js`, with a SHA-256 revision of each.
  - Writes `out/sw.js` = the template, with `self.__PRECACHE = [{url, revision}, …]` and `CACHE = 'hunarsetu-' + <hash of the list>`.
- **The service worker:**
  - `install`: precache the list.
  - `activate`: delete caches whose name ≠ `CACHE`.
  - `fetch`, by request type:
    - **Navigations:** network first with a 3 s timeout, falling back to the cached page for that path, then to cached `/index.html`.
    - **Same-origin GETs for precached files:** cache first.
    - **Everything else, including all API and storage requests:** not intercepted.
- **Registration:** `navigator.serviceWorker.register('/sw.js')` in production builds only.
- **CSP meta:** `default-src 'self'; connect-src 'self' <API_BASE> <any https: for storage>; img-src 'self' blob: data: https:; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'`.
  - `unsafe-inline` is required by Next's static-export bootstrap scripts. Ledger the exact final policy as a ruling.

- [ ] **Step 1: Write the failing e2e tests:**
  - `offlineCaptureSyncsExactlyOnce` (spec 7.4, Review Focus 3):
    1. Log in online and visit capture once.
    2. `setOffline(true)`.
    3. Reload `/worker/`: the page still opens.
    4. Capture with 1 photo; the outbox shows 1 pending.
    5. `setOffline(false)`.
    6. Wait for the outbox to show 0 pending.
    7. As admin through the API, assert exactly **one** evidence row for this worker and task, `SUBMITTED`, with 1 photo.
  - `appShellOpensOfflineOnAColdStart`: a new page in the same context, offline, opens `/login/`.
  - `jsBudgetLoginAndWorker`: sum `(await response.request().sizes()).responseBodySize` for every `script` response on a cold load of `/login/`, then of `/worker/` (logged in). Each total ≤ 307200.
- [ ] **Step 2: Run.** Expected: FAIL. With no SW the offline reload fails; the budget test may pass already, which is fine if it does.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the full e2e suite. Expected: pass. Record both budget totals in the task report.
- [ ] **Step 5: Commit:** `frontend: service worker, installable manifest, offline e2e and JS budget check`

### Task 12: Mentor queue, review and assisted capture

**Files:**
- Modify: `src/app/mentor/page.tsx`
- Create: `src/app/mentor/review/page.tsx`, `src/app/mentor/capture/page.tsx`
- Test: `frontend/e2e/mentor.spec.ts`

**Interfaces:**
- **Queue:**
  - `GET /assessments/queue`, sorted by `dueAt` ascending.
  - Each row: task name, an `ASSISTED` badge when `captureMode === 'ASSISTED'`, the due time, and a red overdue badge.
  - Online-only, with a retry button when offline.
- **Review (`/mentor/review/?id=<evidenceId>`):**
  - The item comes from the queue response, which is cached in memory and refetched if missing.
  - Shows: photos (`photoUrls`, tap to view full size), the worker's note, device and server times, and the rubric as tick-boxes from `rubricJson`.
  - Inputs: rating 1–5 (only when approving) and confidence 1–5, as large segmented buttons, not sliders.
  - Decisions: approve, reject or ask for more. A comment is required for reject and ask-for-more (1A rule) and limited to 1000 characters.
  - Submit: `POST /evidence/{id}/assessments` with `rubricScores` as `{id: boolean}`.
  - **Expired photos:** if a photo fails to load (its presigned URL has expired after 5 minutes), refetch the queue once to get fresh URLs.
  - It never displays other raters' decisions; the API never sends them.
  - On 409 or 403: show the server message and go back to the queue.
- **Assisted capture (`/mentor/capture/`):**
  - Pick a worker from `GET /pilot/workers`, then `CaptureFlow` with `workerProfileId`.
  - Tasks are filtered to the mentor's `tradeId` from `/me/profile`.
  - Uses the same outbox, owned by the mentor's userId.

- [ ] **Step 1: Write the failing e2e tests:**
  - `queueShowsTheSubmittedItemSortedByDue`
  - `approvingSendsRatingConfidenceAndRubric`: then assert through the admin API that the assessment has `rating`, `confidence` and the rubric map.
  - `rejectWithoutCommentIsBlocked`
  - `ratingIsHiddenUnlessApproving`
  - `expiredPhotoUrlIsRefreshed`: intercept the first image request with `page.route` and answer 403. The second load succeeds.
  - `assistedCaptureShowsAsAssistedToTheOtherMentor`
  - `mentorCannotSeeTheirOwnAssistedCaptureInQueue`
- [ ] **Step 2: Run.** Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the mentor e2e set. Expected: pass.
- [ ] **Step 5: Commit:** `frontend: mentor review queue and assisted capture`

### Task 13: Admin onboarding and worker management

**Files:**
- Create: `src/app/admin/onboard/page.tsx`, `src/app/admin/workers/page.tsx`
- Modify: `src/app/admin/page.tsx` (navigation)
- Test: `frontend/e2e/admin-onboarding.spec.ts`

**Interfaces:**
- **Onboard, three forms:**
  - **Mentor:** name, phone, PIN, trade from `GET /trades`, years. Calls `POST /admin/mentors`.
  - **Assessor:** name, phone, PIN. Calls `POST /admin/assessors`.
  - **Worker**, two calls:
    1. `POST /workers {name, phone, dailyRate}` with **no pincode** (runbook rule).
    2. `POST /admin/workers` with consent.
  - **Remembering the listing:** the listing id from call 1 is stored in component state and in `sessionStorage['hunarsetu.pendingListing']` against the phone. A resubmit with the same phone skips call 1 (Review Focus 5).
  - **Consent block:**
    - Shows `GET /consent/current?lang=<worker's language>` in full.
    - A method radio: SELF, or WITNESSED. WITNESSED sets `witnessUserId` to the admin's own `userId`.
    - A required tick-box, "I read this to the worker and they agreed", before submit.
  - Supervisor picker from `GET /admin/mentors`, filtered by the chosen trade.
- **Workers page:** a list from `GET /pilot/workers`. Per row:
  - Change supervisor: `PUT /admin/workers/{id}/supervisor`.
  - Reset PIN: `POST /admin/users/{userId}/pin`.
  - Withdraw consent: `POST /admin/workers/{id}/consent-withdrawal`. Irreversible, so the admin must type the worker's name to confirm.

- [ ] **Step 1: Write the failing e2e tests:**
  - `adminOnboardsAWorkerWhoCanThenLogIn`
  - `onboardingRetryReusesTheListing`: the first account call fails on a phone that's already used by another account (created in setup). Fix the phone and resubmit. Assert through the API that only **one** new listing exists.
  - `consentMustBeTicked`
  - `pinResetLetsTheWorkerLogInWithTheNewPin`
  - `withdrawalNeedsTheTypedNameAndRemovesTheWorkerFromTheList`
- [ ] **Step 2: Run.** Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the admin e2e set. Expected: pass.
- [ ] **Step 5: Commit:** `frontend: admin onboarding with consent, and worker management`

### Task 14: Admin catalogue, backlog, export and competency view

**Files:**
- Create: `src/app/admin/catalogue/page.tsx`, `src/app/admin/export/page.tsx`, `src/app/admin/competency/page.tsx`
- Modify: `src/app/admin/page.tsx` (becomes the backlog dashboard)
- Test: `frontend/e2e/admin-data.spec.ts`

**Interfaces:**
- **Backlog dashboard:** `GET /admin/assessment-backlog`, in three sections:
  - Open, overdue first, with mentor names joined from `/admin/mentors`.
  - Single-rater.
  - **Unassigned:** red, linking to the runbook section "unassigned evidence".
- **Catalogue:**
  - Trades list and a create-trade form.
  - Per trade: tasks with difficulty and a safety-critical flag, and a create-task form.
  - An edit-task form with a **rubric editor**: rows of `textEn`/`textHi` that can be added, removed and reordered, with ids generated as `r1, r2…` and kept stable on edit. It saves `rubricJson` as the 1A array.
  - Editing a task without touching the rubric sends no `rubricJson` (Task 3 keeps it).
- **Export:** two buttons. Each fetches its CSV with the bearer token, then triggers a download through a Blob URL. A 503 (`PILOT_EXPORT_KEY` unset) shows `admin.exportNotConfigured`.
- **Competency (`/admin/competency/?workerId=<listingId>`):**
  - The full explanation table: task, score, `nEff`, then per evidence the age in days, recency, confidence, weight and rating.
  - Plus `ExperimentalLabel`.
  - Linked from each row of the workers page.

- [ ] **Step 1: Write the failing e2e tests:**
  - `overdueItemsAppearFirst`: seed an assignment; overdue status comes from the API's `overdue` flag.
  - `rubricEditRoundTrips`
  - `editingNameKeepsTheRubric`
  - `exportDownloadsBothCsvs`: assert the header lines match 1A's columns.
  - `competencyShowsTermsAndTheLabel`
- [ ] **Step 2: Run.** Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the admin e2e sets. Expected: pass.
- [ ] **Step 5: Commit:** `frontend: admin catalogue, backlog, exports and score explanation`

### Task 15: Assessor practical tests

**Files:**
- Modify: `src/app/assessor/page.tsx`
- Test: `frontend/e2e/assessor.spec.ts`

**Interfaces:**
- **Form:**
  - A worker picker (`GET /pilot/workers`) and a task picker (`GET /trades` and tasks).
  - Score 0–100, an integer field validated before sending.
  - `conductedAt` (`datetime-local`, converted to an ISO instant in the browser's zone) and notes ≤ 1000 characters.
  - Submits with `POST /pilot/practical-tests`.
- **Below the form:** the selected worker's past tests from `GET /pilot/practical-tests?workerProfileId=`.
- **Blindness:** no score, level or assessment of the worker anywhere on the page. Spec §2: assessors cannot see VCIs.

- [ ] **Step 1: Write the failing e2e tests:**
  - `assessorRecordsATestAndSeesItListed`
  - `scoreOver100IsBlockedClientSide`
  - `assessorPageHasNoScoreOrLevel`: the page text contains none of the `score.level.*` strings and no `/competency` request was made.
- [ ] **Step 2: Run.** Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run.** Expected: pass.
- [ ] **Step 5: Commit:** `frontend: assessor practical-test screen`

### Task 16: Whole pilot through the UI, docs and deployment notes

**Files:**
- Create: `frontend/e2e/pilot-flow.spec.ts`
- Modify: `README.md` (frontend section: run, build, test, env; "Known limitations"), `docs/runbook.md` (Vercel, R2 CORS, frontend env, a "worker's phone is lost" step for clearing the device, the offline outbox for coordinators), `frontend/.env.example`

**Interfaces:**
- **Runbook additions:**
  - **Vercel:** root directory `frontend`, build `npm run build`, output `out`, env `NEXT_PUBLIC_API_BASE_URL`, Production Branch `main`.
  - **Backend:** `APP_CORS_ALLOWED_ORIGINS=<the Vercel production URL>`.
  - **R2 bucket CORS rule:** `AllowedOrigins` = the Vercel URL, `AllowedMethods` = `PUT, GET`, `AllowedHeaders` = `content-type`, `MaxAgeSeconds` = 3600.
  - **When a worker reports "stuck sending":** check the backend for the item id, then check the backlog.

- [ ] **Step 1: Write the failing e2e test** `pilot-flow.spec.ts`, `onboardCaptureAssessScoreThroughTheUi`, entirely through the UI except the setup of a trade:
  1. The admin onboards 2 mentors and a worker.
  2. The worker logs in, goes offline, captures, comes back online, and the item syncs.
  3. Both mentors approve in their queues.
  4. The worker's home shows the item approved with its mean rating, and the card still shows `score.notEnough` (1 item < `nEff` 3).
  5. The admin's competency page shows the one term.
- [ ] **Step 2: Run.** Expected: FAIL only if an earlier task left a gap. Fix in the owning file and ledger it.
- [ ] **Step 3: Write the docs.**
- [ ] **Step 4: Run everything once:**
  - Backend: `sh ./mvnw -q test`.
  - Frontend: `npm run lint && npm run typecheck && npm test && npm run build`.
  - The full `npm run e2e` with the stack up.
  - Expected: all pass. Push the branch and confirm all four CI jobs (`Tests (H2, fast)`, `Tests (MySQL 8.4 + Flyway)`, `frontend`, `frontend-e2e`) are green.
- [ ] **Step 5: Commit:** `docs: frontend runbook, deployment and a whole-pilot UI test`

---

## Exit check for this plan

- Every task's tests pass in CI: the backend jobs plus `frontend` and `frontend-e2e`.
- `offlineCaptureSyncsExactlyOnce` and `onboardCaptureAssessScoreThroughTheUi` pass on MySQL with S3-style storage.
- The JS budget test passes, with both totals recorded in the final report.
- Spec §8's real exit check (a one-week trial with 2 mentors and 5 volunteer workers) is **owner work after merge**. It needs the Vercel and R2 setup from the runbook, real phones and the ethics answer. Code can't satisfy it.
