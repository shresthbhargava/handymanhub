# Day 2: signed skill passport, plus the two export changes

**Revision 2.** This revision applies the Opus plan review: all 9 required changes and most of the suggested ones.

**Goal:** A worker can show a skill passport that anyone can verify without trusting the person who shows it. The passport is a signed, minimal record: a name and, for each trade, the count of assessed work and the count of distinct mentors. It travels as a QR code. A public `/verify/` page checks the signature on the phone itself, then asks the server whether the passport is still current. This is spec Phase 4 (§5.5), cut down by the owner's decisions below. The day also covers the two export changes that the Phase 2 analysis needs before its final export.

**Spec:** `docs/superpowers/specs/2026-12-24-hunarsetu-platform-design.md`, sections §4.1 (modules), §5.5 (passport), §6 and §8.

## Owner decisions (binding)

- **Counts only (2026-12-29).** While the experimental label applies, the passport shows evidence counts per trade and no level or score. Do not build the `show-levels` path. The payload carries a version field `v`, so a later format can add levels.
- **Passports are off on the pilot server.** `app.passport.enabled` defaults to `true` and is `false` in `application-pilot.yml`. It may be turned on there only once a consent version covers sharing a passport outside the pilot. That consent must say:
  - the passport goes to anyone the worker shows it to;
  - a shared passport cannot be recalled, only marked "not current" online.

  Writing that consent text is an owner/ethics item. Consent v1 does not cover it: its "Who sees it" section names only the pilot team, mentors and assessors.
- **Open owner question.** Does a trade capped to "Supervised only" still show its counts? Until the owner answers, such a trade is left off the passport. That is the conservative default, because counts alone could suggest competence where the safety cap applies.

## Global constraints

- **Modules.**
  - Add a new module, `passport` (spec §4.1). It may use the root APIs of `scoring`, `identity`, `audit` and `shared`.
  - `pilot` may call `passport` to revoke on withdrawal.
  - `passport` must never import `pilot`, and `scoring` must never import `passport`.
  - Add `"passport"` to `ModularityTest`. `ModularityTest` must stay green.
  - The passport never reads `PracticalTests`.
- **Migration.** The new migration is `V27`. Bump `FlywayOnH2IntegrationTest` to 27 in the same commit.
- **Dependencies.**
  - No new backend dependency.
  - Frontend, exact pins with no caret: `@noble/ed25519@3.2.0` and `qr@0.7.2`. Both have zero dependencies. Verify both APIs against the pinned versions.
- **Pilot switch.** `app.passport.enabled` goes into `PilotProfileConfigTest`'s switches and into the "Pilot switches" startup log line.
- **Tests.** TDD throughout. Run the full `clean` suite before each commit. Never weaken a test. Check CI after every push.

## Task P1: export changes (first; they gate the Phase 2 final export)

- **Untested-evidence rows in `competency.csv`.** Add rows for tested (worker, task) pairs that have no submitted evidence.
  - Build them from the `tests` map that is already loaded and filtered by consent, plus `catalogue.findTask`.
  - `task_score`, `task_score_raw`, `n_eff` and `bias_model` are empty. `counted_evidence` is 0.
  - Merge these rows into the existing order (trade_code, then task_code within each worker), not at the end.
  - The header stays the same.
- **`bias_model.csv`.** Columns: `run_id, method, computed_at, items_used, mentor_pid, n, leniency, shrunk`.
  - It covers the current run only.
  - A run with zero mentors gives one row with the mentor cells empty. With no model at all, the file is the header only.
  - `mentor_pid` is exactly `pseudonymiser.of("mentor", mentorProfileId)`, the same call that `ratings.csv` uses.
  - Write numbers with `BigDecimal.toPlainString`.
  - Add `"bias-model"` to `ExportKind`, and a third button on the admin export page.
- **Export instant.** Every download's `EXPORT_DOWNLOADED` audit row gets the server instant and the SHA-256 of the body.
- **Analysis.**
  - Add `BIAS_MODEL_COLUMNS` and `load_bias_model`.
  - `find_exports` returns three files and requires their dates to match.
  - `phase2` refuses a set where the competency `bias_model` label differs from `"{method} run {run_id}"`.
  - Split 9.3 into two counts: `task_score.isna()` (tested, no evidence) and `counted_evidence==0 & task_score.notna()`.
  - `synthetic.py` emits both kinds of row.
  - `test_exports.py` parses three `new Csv(` calls.
  - Add dated README amendments (2026-12-30, before any data) covering the three files, all three SHA-256s, the run-match rule and the "Known gaps" update.
  - Fold in the deferred Day 1 minor: a weighting test for the stratified ρ, with the estimand stated in words.
- **Tests:**
  - `headersAreExact` and `noRawIdsNamesOrPhonesAppear` extended to `bias_model.csv`;
  - the row order;
  - the zero-mentor run;
  - the EMPTY model;
  - the audit row carrying the instant and SHA-256;
  - the phase2 run-match refusal.

## Task P2: passport backend (`passport` module)

**Keys**
- `PASSPORT_SIGNING_KEY` holds base64 PKCS#8 and is never logged. `PASSPORT_PUBLIC_KEY` holds base64 X.509 SPKI. JDK 17 cannot derive the public key from the private one, so both are given.
- Retired public keys go in a config list: kid to SPKI, with `notAfter`.
- `kid` = b64url(SHA-256(raw public key)), first 8 characters.
- At startup, sign and verify a fixed probe. On a mismatch, or a missing key, issuing answers 503 through `NotConfiguredException`, as `Pseudonymiser.requireKey` does. The app still starts.
- Document how to generate the key: `openssl genpkey -algorithm ed25519`, then `pkcs8 -topk8 -nocrypt -outform DER | base64 -w0`, and the matching SPKI.
- Golden tests use the RFC 8032 §7.1 TEST 1 key.

**Token: compact JWS with EdDSA (spec §5.5)**
- Form: `b64url({"alg":"EdDSA","kid":…}) . b64url(payload) . b64url(sig)`. The signature is over the ASCII of the first two parts.
- The payload is integer-only JSON written by Jackson, with `@JsonPropertyOrder` on records: `{v, pid, name, trades:[{trade, items, mentors}], iat, exp}`.
  - `iat` and `exp` are epoch seconds. `exp` = `iat` + 90 days.
  - `pid` is 16 random bytes, base64url (22 characters).
- Verification always checks the received bytes and never re-serialises them.
- A test pins a maximum token length (QR size).

**Name**
- Taken from the admin-onboarded account name, not free text. The worker chooses full name or first name only.
- NFC-normalised, at most 30 characters, with control and bidi characters rejected.
- The golden test includes a Devanagari name.

**Counts, from a new scoring root API**
- `Competency.evidenceCounts(workerProfileId)`.
- `items` = the items that `VciCalculator.counts()` accepts. That equals `TradeCompetency.evidenceCount`.
- `mentors` = the number of distinct `mentorProfileId` across those items' `latestPerRater`.
- Per trade only. Omit trades with 0 items, and safety-capped trades (owner question above). With no trade left, answer 409.

**Storage**
- `V27__create_passports.sql` creates `passports`: `pid`, `worker_profile_id` (nullable), `kid`, `issued_at`, `expires_at`, `ended_at`, `end_reason`.
- The token itself is not stored.
- On a withdrawal revoke, `worker_profile_id` is set to null.

**Endpoints**
- `POST /api/v1/me/passport` (WORKER).
  - Issuing runs at READ_COMMITTED in this order: `ConsentRegistry.lockWorker(userId)`, then `hasActiveConsent`, then supersede the old passports, then insert.
  - Audited.
  - Returns the token.
- `POST /api/v1/passport/status` (public; the pid goes in the body so it stays out of Caddy's URI log).
  - Answers only `current` or `not_current`. An unknown pid gets the same answer.
  - Not audited and not logged.
  - Rate-limited in its own bucket of 60 per 15 minutes, using the normalised path.
- `GET /api/v1/passport/keys` (public): the current and retired keys, with a long `Cache-Control`.
- With `app.passport.enabled=false`, all three answer 404.
- `SecurityConfig`: the public routes and HEAD are allowed; `/me/passport` is WORKER only.

**Withdrawal**
- `ConsentWithdrawalService.withdraw` calls `passports.revokeAllFor(workerProfileId)` inside its transaction, after the lock.

**Worker revoke**
- `POST /api/v1/me/passport/revoke`. This is the first thing to cut if short of time.

**Tests**
- Sign, then verify. A changed byte fails. A wrong kid fails. An expired passport is "expired", not "not genuine".
- Golden bytes. Devanagari name. Bidi name rejected.
- Issue racing a withdrawal. A withdrawn worker with a still-valid JWT cannot issue.
- Supersede on reissue. Withdrawal makes every pid `not_current`.
- Pilot profile: all 404.
- Anonymous GET/HEAD/POST allowed where public. A non-worker issue is refused.
- Counts exclude withdrawn evidence, cancelled raters, superseded assessments and REJECTED/NEEDS_MORE items.
- The payload has no phone number, no internal ids and no practical-test fields.
- Startup probe mismatch gives 503.
- Rate limit, including encoded paths and the 429-with-CORS case.
- A shared golden token fixture is checked by both JUnit and Vitest.

## Task P3: `/verify/` page (static, public)

- Verification uses `@noble/ed25519` `verifyAsync` with `zip215: false`, so it behaves the same on every browser.
- Keys are fetched from `/api/v1/passport/keys` with plain `fetch` (not the authed client), then cached on the device. An optional bundled copy comes from a build-time env var.
- **States.** Each one is tested and has hi/en text:
  1. Genuine and current.
  2. Genuine, no longer current.
  3. Genuine but expired, judged by the device clock; the issue date is shown.
  4. Genuine, status unknown (offline).
  5. Key unknown on this device, so go online. This is never "not genuine".
  6. Not genuine.
- The verbatim experimental label (spec §5.5) appears on this page.
- Shown as "name on the passport". The page states honestly that offline checking works only after one online visit, on the verifier's own phone.
- Don't register the service worker on `/verify/`.
- `budget.spec.ts` covers `/verify/`.

## Task P4: worker "My passport" page

- Shows the issue button, the QR code (inline SVG from `qr`), the expiry date and "not current" handling.
- The last token is kept in IndexedDB, keyed by user, so the QR code shows offline at a job site.
- The URL is built from `NEXT_PUBLIC_VERIFY_ORIGIN`, a build-time variable, never a preview origin.
- hi/en text with key parity. The `/worker/` page stays within the 300 KB budget.
- `e2e-stack.sh` gets the passport keys. An e2e test issues a token, then verifies it on `/verify/`, then withdraws consent, after which the page shows "not current".

## Review focus

1. Verification is over the received bytes. An unknown kid or missing crypto never shows "not genuine". The experimental label is on `/verify/`.
2. Issuing takes `lockWorker` and checks consent first. Withdrawal revokes inside the same transaction. The pilot profile turns passports off, and `PilotProfileConfigTest` pins that.
3. Counts use exactly the `VciCalculator.counts()` predicate. Distinct mentors come only from live, non-cancelled raters. Nothing comes from PracticalTests.
4. Status leaks no withdrawal reason and is neither logged nor audited. The rate limit matches the normalised path.
5. `bias_model.csv` uses the same run as `competency.csv` and the `of("mentor", id)` pseudonym. `test_exports.py`, `find_exports`, the 9.3 split and the README amendments all change together.

## Out of scope today

- Levels on the passport (owner decision).
- Employer accounts (Day 4).
- The in-app versioned practical-test list (Day 3).
