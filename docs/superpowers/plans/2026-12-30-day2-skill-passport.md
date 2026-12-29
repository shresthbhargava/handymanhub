# Day 2: signed skill passport, plus the two export changes

**Status:** draft. Before any code is written, the next session must give it an Opus plan review. This rule has applied to every plan so far.

**Goal:** A worker can show a skill passport that anyone (for example an employer) can verify, without trusting the person showing it. The passport is a signed record of the worker's current levels per trade, shared as a QR code. A public page checks the signature and answers "genuine and current", "genuine but out of date", or "not genuine". This is spec Phase 4. Also land the two export changes that the Phase 2 analysis needs before its final export.

**Spec:** `docs/superpowers/specs/2026-12-24-hunarsetu-platform-design.md`. Read the Phase 4 row in §8 and the skill-card sections before reviewing this plan.

## Design (to be challenged in the plan review)

- **Signature: Ed25519**, using the JDK's built-in `java.security` (Java 15 and later). No new dependency.
  - The private key comes from an env var, `PASSPORT_SIGNING_KEY`, as base64 PKCS#8, and is never logged.
  - The public key is published at `GET /api/v1/passport/keys` with a key id, so the key can be rotated: old passports keep verifying under their old key id.
- **Payload:** canonical JSON, with a fixed field order and no whitespace. The fields are:
  - `v` (format version)
  - `kid` (key id)
  - `pid` (passport id, a random UUID)
  - `name` (display name the worker chose to show; can be just a first name)
  - `trades` (trade code with its level)
  - `formulaVersion` and `biasModel`
  - `issuedAt` and `expiresAt` (90 days after issue)

  It contains no phone number and no internal ids.
- **Token:** `base64url(payload) + "." + base64url(signature)`. The QR code encodes `https://<app>/verify/#<token>`. Because the token is in the fragment, the server never sees it in its access logs.
- **Verifying offline:** the verify page is static. It checks the signature in the browser with WebCrypto Ed25519, against the published keys, which it also bundles in the app build.
- **Checking status online:** the page then calls `GET /api/v1/passport/{pid}/status` and gets back `current`, `revoked` or `superseded`. Rules:
  - Consent withdrawal revokes every passport the worker has.
  - Issuing a new passport supersedes the old ones.
  - Offline, the page shows "signature genuine; could not check whether it is still current".
- **Endpoints:**
  - `POST /api/v1/me/passport` (WORKER) issues a passport from the worker's current skill card, and is audited.
  - **Decided by the project owner (2026-12-29): evidence counts only.** While the experimental label applies, the passport shows per trade only "N assessed pieces of work, reviewed by M mentors" (approved items, distinct mentors). It shows no level and no score. Showing levels is a later switch (`app.passport.show-levels`, default false), to be turned on only after Phase 2 validates the score. The payload's `trades` entries become `{trade, assessedItems, mentors}`, and `formulaVersion` and `biasModel` are dropped while levels are off.
  - `GET /api/v1/passport/{pid}/status` is public and rate-limited.
  - `GET /api/v1/passport/keys` is public.
- **Storage:** `V27__create_passports.sql`, a `passports` table with columns `pid`, `worker_profile_id`, `kid`, `issued_at`, `expires_at` and `revoked_at`/`superseded_at`. The token itself is not stored; it can be re-derived but doesn't need to be.
- **Pilot profile:** on a `pilot` server, issuing is off by default (`app.passport.enabled: false`) until the ethics approval covers sharing results outside the pilot.
- **Frontend:**
  - The worker screen gets a "My passport" page with a QR code. Rendering the QR code needs a library, so the plan review must decide between adding a small, pinned library and writing a minimal encoder.
  - A `/verify/` page.
  - Hindi and English text, with key parity.

## Export changes (from Day 1)

- **Untested evidence gap:** `competency.csv` gains rows for tested (worker, task) pairs that have no submitted evidence. In those rows `task_score`, `task_score_raw` and `n_eff` are empty, and `counted_evidence = 0`. The header stays the same. Update `PilotExportIntegrationTest` and `analysis/` item 9.3 so the two counts are reported separately.
- **New `bias_model.csv`** with columns `run_id, method, computed_at, items_used, mentor_pid, n, leniency, shrunk`. Mentor pseudonyms use the same key as the other files. Each export also records the instant it was taken, and the analysis README is updated to match.

## Day 1 deferred minors worth folding in

- `find_exports` requires the dates of the two files to match.
- A weighting test for the stratified ρ, and the estimand stated in words.
- The collusion section gets a visible title in its loading and failed states.

## Tests that must exist

- **Signing:** sign, then verify, round-trips. Changing any one byte of the payload fails. A wrong `kid` fails. An expired passport reads as "out of date", not "not genuine".
- **Canonical JSON:** the byte-exact output is pinned by a golden test.
- **Withdrawal:** consent withdrawal makes every status endpoint for that worker answer `revoked`.
- **Privacy:** no phone number and no internal ids appear in the payload.
- **Cross-check:** the frontend's WebCrypto verification accepts a token signed by the backend. This is an e2e test.

## Order

1. Export changes. They are small and independent.
2. Backend passport.
3. Verify page.
4. Worker passport page.

Each step gets its own Opus review, as on Day 1.
