# SDD ledger — plan: docs/superpowers/plans/2026-12-24-hunarsetu-phase-1b-pilot-frontend.md

Spec: docs/superpowers/specs/2026-12-24-hunarsetu-platform-design.md (reachable). Branch: claude/peaceful-darwin-1cflbb, started at ac7eb6d (main 31e88a1 + plan commit).

## Pre-flight scan

| Pair / task | Produces vs consumes | Finding |
|---|---|---|
| T1 ↔ T2 | both edit backend security/error paths | No overlap in files (handler vs JwtFilter/CorsConfig). OK |
| T2 ↔ T7 | `APP_CORS_ALLOWED_ORIGINS` vs e2e stack origin `http://localhost:3000` | Match. OK |
| T2 self | "keep allowCredentials(false)" — current code has `true` | Wording only: set it to false. Ruling P1 |
| T3 ↔ T14 | PUT task without `rubricJson` keeps rubric vs catalogue edit sending none | Match. OK |
| T4 ↔ T12/T13/T14/T15 | `MyProfileDto.tradeId`, `PilotWorkerDto.{userId,workerListingId}`, `MentorSummaryDto` | All consumers use fields T4 defines. OK |
| T5 ↔ T11 | `build` script without/with `build-sw.mjs` | Explicitly staged. OK |
| T6 ↔ T8 | `ApiClient`, `ApiError{status,body}`, `classify` vs outbox error handling; storage PUT via `putBytes` (no auth header) | Consistent; outbox treats storage non-2xx as transient itself, not via classify. OK |
| T7 ↔ T8 | `services.tsx` created T7, outbox added T8 | OK |
| T8 ↔ T9 | `enqueue({ownerUserId, workerProfileId?, taskId, note?, photos})` vs CaptureFlow | `deviceCapturedAt` not in enqueue input: Outbox sets it from its injected `now()` at enqueue. Ruling P2 |
| T8 ↔ T10 | OutboxStatus shows "pending, sending, failed"; Outbox has no "sending" concept | Ruling P3 |
| T9 self | e2e asserts "SUBMITTED with 2 photos" via admin `GET /evidence/{id}`; `EvidenceDto` has no photo count | Ruling P4 |
| T11 self | offline e2e asserts "exactly one evidence row … with 1 photo" through the API; no admin list-by-worker endpoint | Ruling P4 |
| T11 self | CSP `connect-src`/`img-src` "any https: for storage" — e2e storage is `http://127.0.0.1:9000` | Ruling P5 |
| T13 self | `onboardingRetryReusesTheListing` changes the phone, but reuse is keyed by phone; listing phone must equal login phone; `uq_workers_phone` unique | Ruling P6 |
| T1, T3, T4, T5, T6, T7, T12, T14, T15, T16 self | tests vs code vs files | Agree with themselves. OK |

## Rulings

- Ruling P1: T2 sets `allowCredentials(false)` (plan said "keep") — bearer tokens need no credentials mode; current `true` with `*` is the bug being fixed — cost if wrong: none; a cookie-based client later would flip it.
- Ruling P2: Outbox stamps `deviceCapturedAt = new Date(now()).toISOString()` at `enqueue` — capture time is when the worker saves, and the injected clock keeps tests deterministic — cost if wrong: none; display-only field.
- Ruling P3: "sending" = the one item the current drain run is processing; Outbox exposes it through `subscribe` as `{ activeId: string | null }` alongside list changes. Pending = stages `DRAFT_PENDING|PHOTOS_PENDING|SUBMIT_PENDING` minus the active one — cost if wrong: cosmetic.
- Ruling P4: e2e evidence checks use existing endpoints: count via the worker's own `GET /api/v1/me/evidence` (exactly one item with that `taskId`, status `SUBMITTED`), photo count via the assigned mentor's `GET /api/v1/assessments/queue` `photoUrls.length` — no test-only backend endpoint — cost if wrong: none.
- Ruling P5: CSP origins come from env: `connect-src 'self' ${NEXT_PUBLIC_API_BASE_URL} ${NEXT_PUBLIC_MEDIA_ORIGIN}` and `img-src 'self' blob: data: ${NEXT_PUBLIC_MEDIA_ORIGIN}`; new env `NEXT_PUBLIC_MEDIA_ORIGIN` (default `https:`), e2e sets `http://127.0.0.1:9000`; T16 adds it to the runbook/.env.example — cost if wrong: a too-strict CSP blocks photos, caught by e2e.
- Ruling P6: T13 remembers the created listing id (state + `sessionStorage['hunarsetu.pendingListing']` = `{listingId}`) independent of the phone. On resubmit, if name or phone changed, the UI first updates the listing with `PUT /api/v1/workers/{id}` (exists, admin), then calls `POST /admin/workers`. The test stays as written (one new listing, with the corrected phone) — cost if wrong: a stale pending listing if the admin abandons the form; listed on the workers page as a normal listing.
Task 1: dispatched (BASE ac7eb6d, implementer agent a98a259addbb2ad3b, sonnet)
Task 1: reviewer ⚠️ (tested commit 919bdeb vs reviewed 339b990) resolved — controller amended only the commit message (trailer); trees identical.
Task 1: minor (deferred): OutboxSafeErrorsIntegrationTest checks only out-of-range device times; no accepted-boundary case (1970-01-01T00:00:00Z / 9999-12-31T23:59:59.999999Z kept).
Task 1: note: device-time bounds verified on H2 only; MySQL CI job will exercise DATETIME(6).
Task 1: complete (commits ac7eb6d..339b990, review clean)
Task 2: dispatched (BASE 339b990, implementer agent a7973d63edd04fd47, sonnet)
Task 2: DONE_WITH_CONCERNS (edaa440). Concerns handled:
- Ruling T2a: a withdrawn worker's own queued items get 401 (session lost), never the 409 — correct: withdrawal revokes refresh tokens, so the outbox stops (auth) and the items are never sent, which is what withdrawal requires. T8/T10 need nothing extra; the "Evidence was withdrawn" 409 still matters for assisted items (mentor retries) — cost if wrong: none.
- Ruling T2b: implementer also removed two other wildcard CORS configs (SecurityConfig, HandymanHubApplication) and made JwtUtil read the clock once — accepted as in-scope: CORS restriction is ineffective while another wildcard config exists; exp−iat exactness is what the 15-min test pins — reviewer to judge.
- Deploy notes for T16 runbook: set APP_CORS_ALLOWED_ORIGINS; a JWT_EXPIRATION already set on the host overrides 15 min (remove it); Swagger "Try it out" may need the API's own origin listed.
Task 2: minor (deferred): no real-HTTP test that an app 401 on a protected path carries Access-Control-Allow-Origin for the allowed origin (frontend needs it to see 401 and refresh). Covered in practice by T7's browser e2e (login + refresh across origins); if T7 shows a missing header, fix in CorsConfig ordering.
Task 2: complete (commits 339b990..edaa440, review clean)
Task 3: dispatched (BASE edaa440, implementer agent a9fd3d119cdead8a1, sonnet)
Task 3: minor (deferred): putWithEmptyRubricClearsIt doesn't assert the audit row records rubricChanged:true (only the false case is pinned).
Task 3: minor (deferred): no real-HTTP read of rubricJson on the task list (MockMvc only; existing endpoint, new field).
Task 3: complete (commits edaa440..995d162, review clean)
Task 4: dispatched (BASE 995d162, implementer agent a456a0a49076793e0, sonnet)
Task 4: Ruling: reviewer Important (plan-mandated) — brief Step 1 asks one real-HTTP assertion (/me/profile) but the 1A Global Constraint requires one per new endpoint — the Global Constraint binds: add one TestRestTemplate status+body assertion each for GET /api/v1/pilot/workers and GET /api/v1/admin/mentors — cost if wrong: two extra tests.
Task 4: minor (deferred): ProfileController loads WorkerProfile rows twice for /pilot/workers (activeWorkers() then findAllById for district) and reaches the repository directly instead of via ProfileDirectory.
Task 4: fix round 1/5 dispatched (real-HTTP assertions for list endpoints; commits 4d7ee78..ac59b09) — re-review pending
Task 4: fix round 1/5 (1 addressed, 0 open; commits 4d7ee78..ac59b09)
Task 4: complete (commits 995d162..ac59b09, review clean)
Backend tasks 1–4 pushed to origin/claude/peaceful-darwin-1cflbb at ac59b09.
Task 5: Ruling: drop next/font/google from the scaffold (system fonts) — a build-time Google Fonts fetch breaks offline builds/CI behind restricted networks and adds a third-party origin to the CSP — cost if wrong: slightly plainer typography.
Task 5: dispatched (BASE ac59b09, implementer agent a228cd2220d9ba390, sonnet)
Task 5: DONE_WITH_CONCERNS (81d2116; controller amended trailer only → see next line). Concerns:
- ESLint pinned ^9 (eslint-config-next plugins don't support 10) — accepted, devDependency only.
- Added I18nProvider.test.tsx and "type":"module" — reviewer to judge.
- /favicon.ico 404 until Task 11 icons — accepted (T11 adds icons).
- CI frontend job not yet run on GitHub — verified at next push.
Task 5: trailer amended 81d2116 → c50ddc2 (message only)
Task 5: reviewer ⚠️ (report cites 81d2116, head c50ddc2) — message-only amend, trees identical.
Task 5: Ruling: @types/node, @types/react, @types/react-dom devDeps accepted — required by TypeScript for Next; the dependency limit governs runtime deps — cost if wrong: none.
Task 5: Ruling: re-grade reviewer Minor "storage exceptions unhandled" to Important — a throwing localStorage.getItem during render (blocked storage) takes down the whole app on a worker's phone; fix in round 1 — cost if wrong: one try/catch.
Task 5: minor (deferred): no hydration test (renderToString+hydrateRoot with stored en); verified manually in Chrome only.
Task 5: minor (deferred): <title> "HunarSetu" hard-coded English in layout.tsx (brand-name exception or Hindi name).
Task 5: minor (deferred): build/dev prints "Experiments: ⨯ agentUpgrade" (next.config.ts:9); npm ci warns ESLint 9 deprecated (accepted cost of pin).
Task 5: minor (deferred): favicon.ico 404 — T11 lists only manifest icons; T11 dispatch should add a favicon.
Task 5: minor (deferred): README "ci.yml H2 + MySQL test jobs" line doesn't mention the frontend job.
Task 5: Ruling: commit attribution — stop overriding implementers' co-author trailer; a subagent's commit keeps the trailer its own harness sets (it names the model that wrote it); controller commits use the session's trailer. Branch history becomes mixed (Tasks 1–5 say Opus 5.5) — cost if wrong: cosmetic trailer inconsistency; no rewrite of pushed history.
Task 5: minor (deferred): @testing-library/dom (peer of @testing-library/react 16) installed via lockfile but not declared in package.json.
Task 5: fix round 1/5 (2 addressed, 0 open; commits c50ddc2..257b2cb)
Task 5: minor (deferred): I18nProvider module-level `unsaved` not reset between tests (green only because the write test ends by saving 'hi'); comment at :31 omits that the next successful write clears it.
Task 5: complete (commits ac59b09..257b2cb, review clean)
Task 5 pushed (origin at 257b2cb) — first run of CI job `frontend` on GitHub.
Task 6: Ruling: refresh failure semantics — only an HTTP 400/401/403 answer to POST /auth/refresh is "refresh failed" (clear session, fire onSessionLost, throw ApiError(401)); a network rejection or transient (408/429/5xx) during refresh rethrows that error and KEEPS the session — an offline worker must not be logged out because the phone has no signal (spec 5.2 offline-first) — cost if wrong: a dead refresh token is retried later instead of now.
Task 6: Ruling: logout sends POST /auth/logout with {refreshToken} and the access token; it clears the session even when that call fails or is offline (brief) — and never triggers a refresh itself.
Task 6: dispatched (BASE 257b2cb, implementer agent a58ce01b0c109412e, sonnet)
Task 6: DONE_WITH_CONCERNS (6977119). Rulings on concerns (sent back before review — correctness):
- Task 6: Ruling (revises earlier logout ruling): when logout runs with no access token in memory but a stored session (after app restart), it performs one shared refresh first, then POST /auth/logout with the new refresh token; any failure is ignored and the local session is still cleared — shared phones (Review Focus 2) need the server-side revoke — cost if wrong: one extra request at logout.
- Task 6: Ruling: a request that started under user A is never retried under user B — the 401-retry checks the session's userId is unchanged since the request began; otherwise throw ApiError(401) without retry — prevents cross-user replay on shared phones — cost if wrong: an extra failed request after a user switch.
- Task 6: deferred (accepted risk): crash between server rotating the refresh token and IndexedDB save forces re-login (would need a backend grace window); single-flight is per tab (pilot PWA is single-tab). Both to final review / runbook known limitations.
CI on 257b2cb: all three jobs green (H2, MySQL, frontend) — first frontend job run passes.
Task 6: review Needs fixes — Important 1 (pending logout clears+revokes the NEXT user's session; probe-confirmed), Important 2 (hanging network: local session kept until refresh settles → next person restored as previous user). Fix round 1 → resume implementer.
Task 6: Ruling: logout = read session once, clear IndexedDB + memory token immediately, then best-effort refresh(if needed)+revoke with the captured credentials using the refresh promise's AuthResponse (never re-read storage after an await) — supersedes "clear after refresh" — cost if wrong: none (ruling 2's order refresh→revoke kept, only off the local critical path).
Task 6: Ruling: re-grade Minor 4 → in scope: onSessionLost must NOT fire for a deliberate logout (T7's UI would show "session expired" on logout) — pinned by a test.
Task 6: Ruling: re-grade Minor 5 → in scope: onSessionLost keeps a set of listeners and returns an unsubscribe fn — Task 8's outbox and T7's provider both subscribe — cost if wrong: trivial.
Task 6: minor (deferred): retry can be sent with no Authorization header when owner undefined and a concurrent refresh failed (client.ts:45-48) — wasted unauthenticated request; throw ApiError(401) if no token after refresh step.
Task 6: fix round 1/5 dispatched to re-review (commits 6e76fe0..94c3465); implementer choice: logout() resolves after local clear, revoke continues in background
Task 6: fix round 1/5 (4 addressed, 0 open; commits 6e76fe0..94c3465)
Task 6: minor (deferred): logout refreshes only when the captured access token is null, not expired — after an idle >15 min the /auth/logout 401 is ignored and the refresh token stays valid server-side up to 7 days (phone has already forgotten it). Fix: on logout 401, exchange(refreshToken) and post once more.
Task 6: minor (deferred): 10 microtask-offset logout tests are timing-tuned (only the 14-tick case fails without the era guard).
Task 6: complete (commits 257b2cb..94c3465, review clean)
Task 7: Ruling: local Chromium — the container's browsers are built for Playwright 1.63 (/opt/pw-browsers/chromium) while frontend pins @playwright/test 1.66.1; playwright.config.ts uses launchOptions.executablePath from env PLAYWRIGHT_CHROMIUM_EXECUTABLE when set (local: /opt/pw-browsers/chromium); CI runs `npx playwright install --with-deps chromium` and leaves it unset — cost if wrong: a local-only env var.
Task 7: Ruling: moto is installed into a git-ignored venv (frontend/test-results/.venv or similar) by the stack script locally; CI pip-installs into the job Python — no global pip changes.
Task 7: dispatched (BASE 94c3465, sonnet)
Task 7: DONE_WITH_CONCERNS (2a3b7ed). Concern: backend 429 from RateLimitFilter carries no Access-Control-Allow-Origin (curl-verified) although CorsConfig is @Order(HIGHEST_PRECEDENCE) — browser sees a network error, so login.tooMany can never show (and Task 2's deferred minor about CORS on error responses is now real).
Task 7: Ruling: fix in Task 7 as a separate backend commit before review — find why the CORS filter does not wrap RateLimitFilter's response, make CORS run first, add a real-HTTP integration test (429 with allowed Origin carries Access-Control-Allow-Origin; also a 401 on a protected path), and extend login.spec with tooManyAttemptsShowsTheMessage if feasible — cost if wrong: one small filter-order change.
Task 7: accepted departures: npx --yes serve@14; Playwright outputDir test-results/playwright; CI adds npm ci, Maven cache/retry, log upload.
Task 7: concern accepted for review: preflights and disallowed-origin requests to auth paths are now answered by CorsFilter before RateLimitFilter (not counted) — rejected requests never reach login; reviewer to judge.
Task 7: minor (deferred): e2e-stack.sh:76 health curl has no --max-time (hung backend → no timeout/teardown).
Task 7: minor (deferred): AppHeader logout rejection (IndexedDB failure) unhandled — button silently does nothing.
Task 7: minor (deferred): login phone maxLength=10 truncates pasted "+91…"/leading space before trim → phoneInvalid; strip non-digits/+91.
Task 7: minor (deferred): login maps every non-401/429 error to the connection message (400 for malformed email says "check connection").
Task 7: minor (deferred): login tabs lack aria-controls/tabpanel/arrow keys.
Task 7: minor (deferred): no e2e for CUSTOMER branch; workerCannotOpenAdmin checks final URL only (no flash check).
Task 7: minor (deferred): playwright reuseExistingServer locally may test a stale frontend on :3000.
Task 7: minor (deferred): AppHeader and RequireRole load the session separately (name appears after page).
Task 7: complete (commits 94c3465..4286938, review clean) — GitHub frontend-e2e job + MySQL run verified at push.
Task 7 pushed (origin at 4286938) — first GitHub run of frontend-e2e.
Task 8: carried rulings: P2 (deviceCapturedAt stamped from injected now() at enqueue, stored, resent identically), P3 (subscribe exposes {activeId} of the item being sent).
Task 8: Ruling: drain re-checks the current session's userId before each network step and stops the run if it no longer equals the item's ownerUserId (Task 6 concern 4; shared phone) — injected as an optional trailing constructor arg with a SessionStore-backed default — test drainStopsWhenTheUserChangesMidRun — cost if wrong: one IndexedDB read per step.
Task 8: Ruling: putBytes is called with MediaUploadDto.method/headers; storage fetch rejection = network; any non-2xx from storage = transient (never permanent, never auth), and the photo stays uploaded:false so the next attempt re-reserves the same mediaId.
Task 8: dispatched (BASE 4286938, sonnet)
Task 8: DONE_WITH_CONCERNS (e2b2bef; 18 outbox tests). Interpretations for reviewer: db injected as () => Promise<IDBPDatabase>; DONE item's nextAttemptAt holds its sent time; Web Locks + guarded writes for two tabs.
Task 8: Ruling: concern 1 fixed before review — ApiClient tracks which userId its in-memory access token belongs to; request() accepts opts.asUser; if the token's owner ≠ asUser it never sends with that token (refresh from the stored session if that session is asUser's, else throw ApiError(401)); the outbox passes asUser = ownerUserId on every call — prevents a second tab sending B's evidence under A's token — cost if wrong: one extra option.
Task 8: Ruling: concern 2 (FAILED items only discardable, no retry) accepted for the pilot — a permanent 4xx is not fixable on the phone; recorded for final review / runbook.
Task 8: carried to Task 10 dispatch: call navigator.storage.persist() once; on the 'online' event drain ignoring backoff (reset nextAttemptAt for that owner's due items) so an item doesn't wait up to 5 min after reconnecting; consider a fetch timeout (AbortController) in ApiClient/putBytes so a hung request can't stall the drain.
CI on 4286938: all four jobs green, incl. first GitHub run of frontend-e2e (Playwright) and MySQL after the CORS change.
Task 8: review Needs fixes — Important 1: enqueue doesn't enforce 1–4 photos, 1..2,097,152 bytes, note ≤500 → accepted capture later becomes discard-only FAILED (evidence loss path).
Task 8: Ruling: re-grade reviewer Minor 3 → Important: a refresh failure with a 4xx outside 400/401/403 (e.g. 404/405 from a misrouted deploy) is rethrown and classified permanent, turning every due item FAILED — a loss path caused by /auth/refresh, not the evidence; requestAs must map every non-network refresh failure to ApiError(401) (auth: stop, untouched) or transient.
Task 8: Ruling: re-grade reviewer Minor 1 → in scope: storage non-2xx must classify "transient" (marker error), not "network" — Task 10's online-event backoff reset must not fire for an expired-URL 403.
Task 8: carried to Task 10: never show lastError raw on worker routes (server messages are English); map known cases (withdrawn, missing photo) to i18n keys, else a generic localized "could not be sent" message.
Task 8: minor (deferred): activeId shared across owners' runs (flicker if drain(A) while B signed in).
Task 8: minor (deferred): DONE item's nextAttemptAt doubles as sent time — a separate sentAt would be clearer for T10/T11.
Task 8: minor (deferred): tabsTakeTurnsWhereTheBrowserHasLocks asserts only call count; no cold-start asUser test (no held token, stored session = asUser).
Task 8: fix commit 5347149 (EnqueueRejected codes incl. PHOTO_NOT_JPEG; refresh faults → transient; storage non-2xx → transient marker).
Task 8: carried to Task 10: store the last failure kind on the item (e.g. lastErrorKind) so the online-event backoff reset applies to network failures only.
Task 8: Ruling: a 404/405 from the evidence endpoints themselves (valid token, misrouted deploy) still makes items FAILED — accepted for the pilot: a real 404/405 there is a deploy fault caught by the runbook's post-deploy smoke test (T16 to document) — cost if wrong: items from a broken deploy window need re-capture.
Task 8: fix round 1/5 (3 addressed, 0 open; commits 3a08f73..5347149)
Task 8: complete (commits 4286938..5347149, review clean)
Task 8: carried to Task 9: compressPhoto must return Blobs typed exactly 'image/jpeg' (enqueue rejects other/empty types as PHOTO_NOT_JPEG); CaptureFlow maps every EnqueueRejected.code to hi+en messages.
Task 8 pushed (origin at 5347149).
Task 9: Ruling: task list source — a worker profile has no trade (MyProfileDto.tradeId is the mentor's), so CaptureFlow's loader fetches GET /api/v1/trades then GET /api/v1/trades/{code}/tasks for each, groups by trade, and caches {trades, tasks} in the session store key 'tasks' — cost if wrong: N+1 small public reads once per online visit.
Task 9: carried ruling P4 — e2e verification reads the worker's GET /api/v1/me/evidence (exactly one item with that taskId, status SUBMITTED) and the photo count / dimensions from the supervising mentor's GET /api/v1/assessments/queue photoUrls (there is no admin GET /evidence/{id}).
Task 9: dispatched (BASE 5347149, sonnet)
Task 9: DONE_WITH_CONCERNS (568dfbc). Concerns:
- Server 409s byte-identical photos at submit → item FAILED; CaptureFlow now refuses duplicates when added (outbox enqueue doesn't) — reviewer to judge where the guard belongs.
- Leaving the capture screen offline may hit the browser offline page until the SW caches the shell → Task 11 (SW precache) covers; Task 11 offline e2e must navigate capture → home offline.
- Unsaved photos lost if Android kills the tab during camera — accepted (not reproducible here); runbook note.
- CaptureFlow takes a `trades` prop too (TaskResponse has no trade); cached list used if network > 4 s — accepted.
Task 9: review Needs fixes — Important 1: task tiles, Change task and Retry buttons lack the icon+text the Global Constraints require.
Task 9: Ruling: re-grade Minor 1 → in scope: offline-save e2e races (click doesn't wait for enqueue commit; page.goto may abort it) — a flaky CI test costs every later task; block API/storage via page.route and poll stored() for DRAFT_PENDING before unblocking.
Task 9: Ruling: duplicate-photo guard stays in CaptureFlow (byte compare after compression; server hashes stripped upload) — reviewer agrees; a second check in enqueue optional, not added.
Task 9: minor (deferred): add-photo errors render below the note field (may be off-screen); late onDone after unmount still redirects; tasks loader has no timeout without cache and shows "connect once" for server errors too; toBlob-null message blames the file (likely low memory) and is untested; orientation option untested; unsaved photos live only in page state.
Task 9: carried to Task 11: offline e2e must cover capture → save → land on /worker/ offline with the "saved" state visible (router.replace while offline).
Task 9: fix commit 6b6b5a4 — offline test holds (not aborts) API/storage requests since no retry trigger exists until Task 10; Task 10 can switch to abort+retry.
Task 9: fix round 1/5 (2 addressed, 0 open; commits 568dfbc..6b6b5a4)
Task 9: Ruling: the add-photo control is a <label> wrapping <input type=file capture> styled as a button — accepted as meeting "every action is a button or link": the native file input inside a label is the accessible, keyboard-operable pattern for opening the camera; a <button> calling input.click() adds nothing — cost if wrong: a markup change.
Task 9: minor (deferred): test title savingWorksWithNoNetwork overstates (requests held, not offline); outboxStages helper throws if store missing; Remove button aria-label doesn't contain visible text (WCAG 2.5.3).
Task 9: complete (commits 5347149..6b6b5a4, review clean)
Task 9 pushed (origin at 6b6b5a4).
Task 10: carried rulings (from T8/T9 ledger): (a) navigator.storage.persist() once at worker home mount; (b) item records lastErrorKind ('network'|'transient'); the 'online' event resets nextAttemptAt to now for this owner's items whose lastErrorKind is 'network', then drains; (c) never show lastError raw — map withdrawn / missing photo to i18n keys, else a generic localized "could not be sent"; (d) offline e2e that held requests may switch to abort+retry now that triggers exist.
Task 10: Ruling: request timeouts — ApiClient.request accepts opts.timeoutMs (AbortController; timeout = network error); the outbox uses 30 s for API calls and 120 s for photo putBytes, so a hung 2G request can never stall the shared drain run forever — cost if wrong: a slow-but-alive upload over 120 s retries (idempotent).
Task 10: dispatched (BASE 6b6b5a4, sonnet)
Task 10: DONE_WITH_CONCERNS (aac74ed, fcd09bf). Concerns: offline logout can hit browser error page until T11 SW (implementer added /worker/ prefetch on capture page); after restart/new login a network-failed item waits out backoff unless 'online' fires; Hindi strings need native-speaker check (owner item).
Task 10: Ruling: on worker-home mount also call wakeNetworkWaiting(owner) before draining — opening the app is a fresh attempt; network-failed items should not wait up to 5 min — to be applied in the fix round (or alone if review is clean) — cost if wrong: one extra attempt per app open.
Task 10: review Needs fixes — Important 1: one ExperimentalLabel after the whole "My work" list; a 4/5 rating can be screens away from it.
Task 10: Ruling: NOT_ENOUGH_EVIDENCE still shows evidenceCount (a count of the worker's own items, not a score) — "no number" in the brief means no level/score number; the count is the progress a new worker most needs — cost if wrong: one line of UI.
Task 10: minor (deferred): offline fallback (useSaved/OfflineNote), persist() and SkillCard level branch untested; useSaved drops shown data if earlier put failed then refetch fails; hung refresh exchange has no own timeout; online during an in-flight send that later fails as network isn't woken; task names loaded once (no retry); preferredLocale is device-wide across users; offline note also covers 500/401; e2e profile-language assertion can pass early.
Task 10: fix round 1/5 (findings 1–2 addressed; finding 3 count addressed; re-review flags the NOT_ENOUGH bar's progress value)
Task 10: Ruling (clarifies my ruling 3): under NOT_ENOUGH_EVIDENCE the bar shows progress of effective evidence toward the nEff≥3 threshold — a quantity-of-evidence indicator, not a competence score — so it stays (no visible number, no level); "no strength number" meant no visible percentage/level, which holds — cost if wrong: hide one <progress> element. Final review to weigh.
Task 10: minor (deferred): card-level ExperimentalLabel shows while trades still loading (!trades?.length); a hung wakeNetworkWaiting would delay the first mount drain (interval/online still drain).
Task 10: complete (commits 6b6b5a4..8229481, review clean after ruling)
Task 10 pushed (origin at 8229481).
Task 11: carried: favicon (T5 minor); offline e2e must cover capture → save → land on /worker/ offline showing the pending item (T9); offline logout must reach /login/ from cache, not the browser error page (T10); CSP connect-src uses NEXT_PUBLIC_API_BASE + NEXT_PUBLIC_MEDIA_ORIGIN (P5).
Task 11: dispatched (BASE 8229481, sonnet)
Task 11: DONE_WITH_CONCERNS (e658f18). JS budget (br): /login/ 160,735 B, /worker/ 169,202 B (≤307,200). Concerns → T16 runbook: verify Vercel serves /sw.js (no-cache headers) and install; prod must set NEXT_PUBLIC_MEDIA_ORIGIN or CSP blocks photos. Departures: precache URLs '/' and '/login/' rather than index.html; Next error pages excluded; extra offline-logout test — reviewer to judge.
Task 11: Ruling: CSP (e2e build) = default-src 'self'; connect-src 'self' <NEXT_PUBLIC_API_BASE_URL> <NEXT_PUBLIC_MEDIA_ORIGIN>; img-src 'self' blob: data: <NEXT_PUBLIC_MEDIA_ORIGIN>; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline' — unsafe-inline needed by Next static-export bootstrap; no blanket https: — cost if wrong: an unset media origin in prod blocks photo upload/preview (runbook).
Task 11: review Needs fixes — Important 1: production build without NEXT_PUBLIC_MEDIA_ORIGIN silently blocks every photo PUT (CSP) → outbox retries forever; add a build-time guard.
Task 11: Ruling: re-grade Minor 1 (old/new build mixing) and Minor 2 (5xx navigation) into the fix round — every deploy hits the mixing path and recovery depends on unverified Next behaviour; the fix is small: cache-first only for content-hashed /_next/static/, RSC .txt payloads network-first with the 3 s fallback, 5xx navigation → cached fallback; plus Range bypass (one line) — cost if wrong: slightly slower online client navigation.
Task 11: minor (deferred): cache lookups before fetch (latency); urlOf encodeURIComponent vs pathname for future @-segments; SW from a prod build survives into next dev; CSP lacks base-uri/form-action, frame-ancestors needs a Vercel header (runbook); manifest "any maskable" combined; budget excludes SW precache download and post-networkidle scripts; RED never reached offline assertions; no build-swap e2e.
Task 11: carried to T16 runbook: Vercel must run `npm run build` (build-sw) and serve /sw.js no-cache; all 49 precache URLs must be non-redirected 200; exact media origin (path-style vs bucket subdomain); frame-ancestors header.
Task 11: runbook carry: NEXT_PUBLIC_MEDIA_ORIGIN must be set for Vercel Preview too (guard refuses remote-API builds without it).
Task 11: fix round 1/5 (4 addressed, 0 open; commits e658f18..c2e12e0)
Task 11: minor (deferred): networkFirst (5xx fallback, no-copy passthrough, timeout) has no committed test — only an uncommitted browser script.
Task 11: complete (commits 8229481..c2e12e0, review clean)
Task 11 pushed (origin at c2e12e0).
Task 12: Ruling: "assert through the admin API" — no admin single-assessment read exists; use GET /api/v1/pilot/export/ratings.csv (admin) if its columns carry rating, confidence and rubric; otherwise assert the captured POST body ({decision,rating,confidence,rubricScores}) + its 201 response + the worker's /me/evidence outcome — no new backend endpoint in 1B — cost if wrong: a weaker proof of the stored rubric map.
Task 12: dispatched (BASE c2e12e0, sonnet)
Task 12: DONE_WITH_CONCERNS (97c4de1). ratings.csv has no rubric columns → asserts POST body + 201 + /me/evidence (per ruling). Concern: pilot worker list (names, districts) cached on the mentor's phone for offline assisted capture survives logout. Minors: English heading "Which task did you do?" in assisted mode; server refusals matched by message text with localized fallback.
Task 12: Ruling: the cached pilot worker list is personal data of other people — it must be keyed by the mentor's userId and deleted on logout and on session loss (like the token), never shown to another user; offline assisted picking stays — to be applied in the fix round — cost if wrong: an offline mentor who logged out can't pick a worker until online again.
Task 12: review Needs fixes — Important 1: pilot worker list (saved:<mentorId>:/api/v1/pilot/workers) survives logout/session loss; SessionStore.clear() deletes only "current".
Task 12: Ruling (widens my earlier one): SessionStore.clear() deletes every saved:* key (worker's own results too) — logging in again needs the network anyway, so nothing offline is lost; an in-flight useSaved load must not write back after the session it started under is gone — cost if wrong: a re-login shows "loading" instead of last results for a moment.
Task 12: Ruling: re-grade Minor 2 (review notice not keyed by user — could show to the next mentor on a shared phone, Review Focus 2) and Minor 1 (Back active while sending; late router.replace after unmount; silent failure) into the fix round — both small — cost if wrong: minutes.
Task 12: minor (deferred): rubric items without text/duplicate ids/malformed JSON handled silently; zoom dialog close drops focus and enlarged img has no onError; failed assisted items don't name the worker; every queue failure says "check connection"; worker-list retry gives no feedback; English heading in mentor mode.
Task 12: fix round 1/5 (3 addressed, 0 open; commits 97c4de1..cc010df)
Task 12: minor (deferred): single notice slot — a later "sent" can overwrite an unseen notSent; a late finish doesn't refresh the queue list; ApiClient.login/keep overwrite current without clear() (A's saved:* stay if B logs in over A's session — check whether /login/ is reachable while signed in) → final review.
Task 12: complete (commits c2e12e0..cc010df, review clean)
Task 12 pushed (origin at cc010df).
Task 13: dispatched (BASE cc010df, sonnet); carries ruling P6 (pendingListing keyed by listingId, PUT /api/v1/workers/{id} on changed name/phone).
Task 13: DONE_WITH_CONCERNS (0c1661b). Concerns: backend PUT /workers/{id} with a taken phone returns 500 (UI treats any 500 there as duplicate phone); lost POST /workers response leaves no listing id → resubmit stuck on "phone already on a listing"; abandoned forms leave an orphan listing (P6 cost); consent text opens with an English "DRAFT" line.
Task 13: Ruling: a 500 for a unique-phone conflict is a backend defect of the same class Task 1 fixed — fix in this task's fix round: PUT /workers/{id} (and POST /workers if the same) returns 409 on a taken phone, with a real-HTTP backend test; the UI then maps 409 only — cost if wrong: a small backend change in a frontend task.
Task 13: Ruling: lost POST /workers response → runbook known limitation (admin edits/deletes the stray listing from the workers marketplace screen, then retries); no adopt-by-phone logic — adopting a listing by phone could attach another person's listing — cost if wrong: rare manual cleanup.
Task 13: owner item: consent text (server content) begins with an English "DRAFT" line — final ethics-approved Hindi/English text must replace it before the pilot.
Task 13: review Needs fixes — I1: pending-listing banner hidden if its GET fails; submit not blocked → a different person can rename the old listing; key survives logout in same tab. I2: withdrawal dialog can't tell same-named workers apart (partly plan-mandated). I3: frontend must map the planned backend 409.
Task 13: Ruling: pendingListing sessionStorage key is also removed at logout (same path as SessionStore.clear) — cost if wrong: an abandoned form loses its pending id after logout (orphan listing, already accepted).
Task 13: minor (deferred): "already added" silently drops corrections; no-mentor-in-trade unexplained; Back/header active mid-send; repeated Escape may force-close the withdraw dialog; PINs shown in clear (type=text); runbook: never retry a lost POST /workers with a different phone; no tests for double submit / stale-consent reload / 404 pending listing.
Task 13: fix commit c8133e6 (I1–I3). POST /workers duplicate phone was 400, now 409 too.
Task 13: Ruling (reverses my logout-clears-pendingListing ruling): keep the sessionStorage key across logout — with the banner always shown and submit blocked until the listing's name is visible, a surviving key is safe (the next admin sees whose listing it is and continues or discards), while clearing it strands the retry on "number already used" with no UI way out — cost if wrong: a same-tab next admin sees a pending listing banner.
Task 13: flaky-test watch: offline e2e "SW not in control after 20 s" failed once in each of 2 full runs (41 tests), 15/15 when run alone; cause not established → check CI's frontend-e2e after push; if it recurs, systematic-debug before Task 14 lands.
Task 13: round 2 commit f844c25. Flaky hypothesis (unverified): under 2 parallel workers a precache fetch from serve fails → all-or-nothing addAll fails install, no retry within 20 s. Same mechanism on a real 2G phone = SW not installed until a later load → final review / T16 to weigh install retry.
Task 13: fix rounds 2/5 (3 addressed, 0 open; commits 0c1661b..f844c25)
Task 13: minor (deferred): savePhoneChecked maps any DataIntegrityViolation on workers save to "Phone already registered" (match uq_workers_phone); WorkerService.update doesn't filter withdrawnAt; banner GET has no timeoutMs; frontend 409 mapping keys on message text "Phone already registered:".
Task 13: complete (commits cc010df..f844c25, review clean)
Task 13 pushed (origin at f844c25).
Flake confirmed in CI: c2e12e0 frontend-e2e failed — offline.spec.ts:97 loggingOutOfflineStillShowsTheLoginScreen, appSaved predicate timeout 20 s (19 passed). Ruling: stop and root-cause before Task 14 — a flaky CI gate devalues every later run and the likely cause (SW install failing) is a product defect on weak networks — cost if wrong: one debugging dispatch.
SW flake: root cause (evidence: install succeeded 71/71, serve 200/304 only) — a page whose navigation began before activation loads just after clients.claim() and stays uncontrolled; fix af18376: page posts "claim" once ready resolves with no controller, SW answers with clients.claim(). New e2e failed 3/3 → 5/5; stress 90/90; full 42/42 ×3. Per-file precache retry not added (install failure ruled out by evidence).
SW flake: minor (deferred): admin-onboarding.spec.ts:230 failed once pre-fix, not recurred; capture page makes one tasks request per trade; long repeated runs hit the login rate limit (429).
SW flake: review approved (independent repro without interception). minor (deferred): claim() may reject InvalidStateError if superseded (harmless); shift-reload page now claimed after load.
SW flake: complete (commit af18376)
Task 14: dispatched (BASE af18376, sonnet)
Task 14: implementer BLOCKED — it reports a mid-run message attributed to the user ("why you are using sonnet use opus"); not seen in the controller's conversation → unverified; asking the user before changing models. Uncommitted: frontend/src/i18n/messages/{en,hi}.json (new admin.* keys). Implementer notes: CSV headers in pilot/service/PilotExportService.java; PUT task clears an omitted nosCode (send it back); backend rubric ids may be integers but parseRubric keeps only strings (existing gap); due = submit + 72 h fixed → overdue only via page.route rewrite of API-seeded data; a trade with no mentors gives "unassigned"; useOnline keeps stale data on path change (key by path).
User ruling (via AskUserQuestion): Opus for every remaining implementer and reviewer (Tasks 14–16 and the final review). Task 14: re-dispatched on opus (BASE af18376); uncommitted i18n edits left for it to keep or discard.
Task 14: DONE_WITH_CONCERNS (2b4c581). Overdue via page.route rewrite of the overdue flag only (dueAt kept later, so order proves the flag drives it). parseRubric accepts integer ids (stringified); useOnline fixed for path change. Concerns: runbook link to GitHub main docs/runbook.md#unassigned-evidence (T16 adds it); any 503 → exportNotConfigured; create-task requires ≥1 rubric row (backend allows none); edited rubric keeps only id/textEn/textHi — other stored fields dropped (reviewer to judge against the 1A rubric shape).
Task 14: review (opus) Needs fixes — I1: create-task form stays enabled during an edit save; both onSaved rebuild from the render-time list → a stale list can later PUT old name/difficulty/nosCode/rubric over newer values.
Task 14: Ruling: re-grade into the fix round (small, related): M1 carry unknown rubric item keys through ({...item, id, textEn, textHi}) — silent loss of stored data class; M3 <fieldset disabled={sending}> around forms (same fix family as I1); M5 503 → exportNotConfigured only when body.message matches the PILOT_EXPORT_KEY message, else network; M9 e2e date computed before the click (CI flake) — cost if wrong: a few lines each.
Task 14: minor (deferred): rubric ids reusable across sessions (in-place text edits keep id; recorded rubric_scores keys may refer to changed text — analysis concern); trade switch mid-edit discards edits silently; object URL revoked after 1 s (raise to ~30 s); failed mentor-list load blanks backlog (degrade to ids); report's "every test checks 48px" overstated.
Task 14: carried to T16: runbook heading must produce #unassigned-evidence; link is github.com/.../blob/main/docs/runbook.md — a private repo 404s for coordinators without GitHub access.
Task 14: fix round 1/5 (5 addressed, 0 open; commits 2b4c581..aabc914)
Task 14: minor (deferred): globals.css `.task-form > button + button` no longer matches (Cancel inside fieldset) → Cancel loses full-width layout; value-form setData from a stale closure writes the old path tag (no caller does).
Task 14: complete (commits af18376..aabc914, review clean)
Task 14 pushed (origin at aabc914).
Task 15: dispatched (BASE aabc914, opus).
Task 15: DONE_WITH_CONCERNS (cb00118). /pilot/workers gives assessors no score fields; blindness e2e proven by a temporary forbidden call; ExperimentalLabel off per ruling 5; RoleHome.tsx deleted (unused). Concerns: assessors see each other's marks (anchoring); POST has no idempotency key (lost answer → resend makes a 2nd row; page says "may or may not be saved" and reloads); future-time check uses phone clock; Devanagari digits accepted.
Task 15: Ruling: assessors must not see other assessors' marks — anchoring defeats the independent check the practical test exists for (spec §2 blindness) — the server filters GET /pilot/practical-tests to the caller's own rows when the caller is ASSESSOR (admins still see all), with a real-HTTP backend test; applied in the fix round — cost if wrong: an assessor can't see a colleague's earlier mark.
Task 15: review (opus) Needs fixes — I1: page lists every assessor's marks (anchoring; violates ruling 5 + spec §2); I2: conductedAt defaults to page-load time and is kept after saves → later marks silently stamped stale.
Task 15: Ruling: re-grade Minor 1 (a 401 shown as "may or may not have been saved" — an unsent mark could be abandoned) and Minor 6 (Saving-state assertion depends on an 800 ms timer — CI flake) into the fix round — cost if wrong: a few lines.
Task 15: minor (deferred): duplicate window after a lost response (needs a backend client UUID — final review); mixed-script digits accepted, untested; request watcher misses late timers and hard-codes localhost:8081; weak date assertion; DST gap/overlap untested.
Ledger backup committed and pushed (cff4379, docs/superpowers/sdd-ledger/) at user's request; remove before any PR; refresh the copy when pausing again.
Task 15: fix commit d75367b (server filters practical tests to the caller for ASSESSOR + client filter; conductedAt follows clock; 401 "not saved"; held-promise test). Backend H2 400/0 fail; unit 247; e2e 51/51. New concern: a session-ending 401 redirects to login so the "not saved" message only flashes (unsent mark lost without a draft) → final review.
Task 15: NEXT (paused overnight at user's request): scoped re-review of aabc914..d75367b fix diff (cb00118..d75367b, excluding cff4379 docs) on opus, then close Task 15, then Task 16, then final review.
Task 15: fix round 1/5 (4 addressed, 0 open; commits cb00118..d75367b)
Task 15: minor (deferred): refresh-at-submit path for an untouched conductedAt untested (only the post-success reset is).
Task 15: complete (commits aabc914..d75367b, review clean)
Task 16: dispatched (BASE e6c2f62, opus) with task-16-carries.md compiled from the ledger.
Task 16: DONE_WITH_CONCERNS (636b5b3). Pilot test passed first run (no gaps). Backend 400/0 fail; unit 247; e2e 52; JS budget now /login/ 167,810 B, /worker/ 178,029 B (≤307,200). Concerns: rate limiter (5 req/15 min per IP, one bucket for login+pin-login+register+refresh) counts refresh; vercel.json only in the runbook, not committed; Vercel "Other" preset untested; each Preview URL needs CORS + R2 entries.
Task 16: Ruling: the shared IP bucket is a pilot blocker, not a doc note — phones behind one hotspot or carrier NAT refresh every 15 min, so 6+ users on one IP get 429 on refresh and are logged out; refresh tokens are unguessable, so brute force isn't the threat there — move /auth/refresh to its own per-IP bucket with a generous configurable limit (default 60/15 min), keep login/pin-login/register on the existing bucket (pin-login also has per-account lockout), and document the exact env var to raise the login limit at a pilot site sharing one IP; real-HTTP test — cost if wrong: refresh abuse is bounded by 60/15 min/IP instead of 5.
Task 16: Ruling: commit frontend/vercel.json (sw.js no-cache, frame-ancestors header) rather than only describing it — reproducible config beats a hand-copied snippet; brief's file list was not exhaustive — cost if wrong: one file to delete.
Task 16: ruled fix 729ba43 (refresh own bucket 60/15 min, RATE_LIMIT_MAX_REQUESTS / RATE_LIMIT_REFRESH_MAX_REQUESTS verified on the real jar; frontend/vercel.json committed). Backend 405/0 fail; e2e 52. Concern: vercel.json top-level keys unverified against Vercel's schema (proxy) → first deploy + smoke test.
Task 16: review (opus) Needs fixes — I1: e2e-stack.sh sets only RATE_LIMIT_MAX_REQUESTS=1000; refresh now runs at the production 60/15 min from 127.0.0.1 → reruns/retries/growth can 429 (CI uses the same script).
Task 16: Ruling: re-grade into the fix round (docs, trivial): M1 refresh-capacity wording (renewal on every app open, not only every 15 min); M2 add a post-deploy smoke step checking that two networks get independent X-RateLimit-Remaining (Railway forward-headers / RemoteIpValve trust); M3 runbook bullet lists run together — cost if wrong: minutes.
Task 16: minor (deferred): RefreshRateLimitIntegrationTest builds an HttpClient per request.
Final review must check: RateLimitFilter.shouldRateLimit matches raw getRequestURI() exactly — a percent-encoded path (/api/v1/auth/%6Cogin) may reach login unlimited (pre-existing; per-account PIN lockout limits impact).
Task 16: fix round 1/5 (4 addressed, 0 open; commits 729ba43..cf80164)
Task 16: minor (deferred): runbook internal-proxies advice gives no literal regex and warns only against .* (any too-wide range, or unescaped dots, opens the same bypass); smoke-step readings 4/3/4 assume limit 5 (word relative to the limit); RateLimitFilter comment still says "Render deployment"/"portfolio project".
Task 16: complete (commits e6c2f62..cf80164, review clean)
Task 16 pushed (origin at eba71da); CI check pending (exit check).
Final review: dispatched (opus) on 31e88a1..eba71da (package excludes lockfile, ledger backup, images; 748 KB — reviewer reads in passes).
Final review (opus): With fixes. Review Focus 1–5 all hold. I1: CI red at eba71da — frontend-e2e admin-onboarding.spec.ts:230 aLostAnswerDoesNotRenameTheOnboardedWorker (recurred). I2: RateLimitFilter matches raw getRequestURI — /api/v1/auth/%6Cogin reaches the controller unlimited (probe-confirmed); email login has no per-account lockout → admin password brute-forceable.
Final: Ruling: fix wave = I1 (root-cause first), I2, plus Minors 1 (login over an existing session clears/revokes the previous user), 2 (refresh exchange gets its own ~60 s timeout), 4 (CI timeout-minutes + health curl --max-time), 6 (mentor capture "no tasks" when only profile failed), 7 (worker home sections never load if outbox list can't be read) — all small and user-facing — cost if wrong: one fix wave.
Final: Ruling: Minor 3 (practical-test idempotency) stays deferred — export uses latestFor(worker, task), so a duplicate row doesn't change analysis data — cost if wrong: a duplicate row in the admin list.
Final: Ruling: Minor 5 (strength bar full once a level is shown) stays as plan-mandated — nEff/3 is the plan's formula; a graded bar needs a design decision by the owner — cost if wrong: the bar carries no information above the threshold.
Final: fix wave dispatched (opus, BASE eba71da).
User instruction: 'also form opus review before tasks as i want top notch product' → read as: Opus for every review, plus an Opus review of each task's brief/plan before implementation starts in future work. Applied: the fix-wave re-review runs on opus; future phases get an opus pre-implementation brief review per task.
Final fix wave: DONE_WITH_CONCERNS (f4136a1 rate limiter on decoded path; b3edb33 e2e blocks SW where specs intercept; 085d223 login-over-session clear/revoke + refresh 60 s deadline; 8d7f146 CI timeouts + curl --max-time; 5e68c1c mentor capture message + worker home without outbox; 07c279f mentor spec waits for logout). Fix 1 root cause: page.route misses requests from a SW-controlled page (~4% of runs the POST went to the server); test harness, not product. mvn 406/0 fail; unit 253; e2e 55 ×2; flaky test 10/10.
Final fix wave: concerns: three intercepting specs now run with SW blocked; `..` segments in rate limiter untested (firewall expected to reject); same-user re-login doesn't revoke the old refresh token; new hi/en strings need owner review; CI not yet run on new head.
Final fix wave re-review (opus): Clean — all 7 addressed; rate limiter probe: double-encoded, .., %2F, %00 rejected 400 by firewall/Tomcat; RED reproduced for fixes 2/3/4/7.
Final: minor (deferred): login() rejects if session.clear() fails after tokens issued (new refresh token orphaned); worker home refetches cards once after a failed-then-ok outbox read; logout skips the unsent warning if the outbox can't be read; same-user re-login doesn't revoke the old refresh token; new strings mentor.loadFailed / outbox.readFailed need owner wording review.
Final: complete — CI green at 07c279f (all four jobs + Vercel preview); exit check met: offline + pilot-flow pass on MySQL with moto S3; JS budget /login/ 167,810 B, /worker/ 178,029 B (brotli, ≤307,200). Awaiting the user's choice: merge / PR / keep.
