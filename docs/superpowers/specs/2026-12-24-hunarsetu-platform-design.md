# HunarSetu — Platform Design (all phases)

Date: 2026-12-24 · Status: draft, awaiting approval · Base code: `shresthbhargava/handymanhub`

Decisions marked **(decided)** came from the owner in conversation. Decisions marked **(call)** were made by the designer and are open to correction.

---

## 1. Intent

HunarSetu is a platform for blue-collar workers (electricians, plumbers, masons) in India. Its central claim is the one the Phase-I report makes: **registration is not competency.** e-Shram records that a worker exists and NCS lists jobs. Neither records whether a person can actually do a specific wiring task safely. HunarSetu produces that missing signal:

> **What mentor-verified evidence exists that this worker can perform this task, and how sure are we?**

It merges two existing pieces of work:

- **HandymanHub** is a working, tested Spring Boot service. Customers find workers and book them, admins manage the catalogue, and customers leave reviews. It was hardened in PR #1: object-level authorization, a double-booking fix, CI on H2 and MySQL.
- **HunarSetu Phase-I** is the EBCAF framework. A worker submits evidence, a mentor rates it, and the scores feed the Verified Competency Index (VCI). The report describes this code, but it is not in any repository, so it is rebuilt here, not ported.

The two meet at one point: **a completed booking is evidence.** A real job for a real customer is exactly what the framework wants a mentor to verify.

**Why (owner):** the project is both the EPICS Phase II deliverable and the owner's flagship Java backend portfolio project. Phase II is a **real pilot with real users (decided)**: one trade, one district, 5–8 mentors and 15–25 apprentices. The pilot tests whether the VCI rank-correlates with blinded practical tests.

### Success looks like

1. **Pilot:** 15–25 apprentices submit evidence for 8+ weeks. Mentors assess it within 72 hours. The analysis reports a Spearman correlation between VCI and blinded practical-test scores, with a confidence interval, whatever the result is. A null result, honestly reported, still counts as success. Faking a result is failure.
2. **Engineering:** every score is reproducible from stored evidence, every state change is audited, and the system survives a bad network, a double tap and a retry.
3. **Career:** the owner can explain and defend every design decision below in an interview.

### Anti-goals (failure even if it technically works)

- The score is presented, anywhere, as a certification. Until validated, it is labelled *experimental*.
- A worker without a smartphone, or who can't read English, can't take part.
- A mentor can quietly inflate their own apprentices' scores.
- Workers' photos, phone numbers or locations leak, or are kept after consent is withdrawn.
- Employer and hiring features get built before the pilot produces data.

### Non-goals (all phases unless stated)

Payments and escrow · in-app chat · native Android/iOS apps · ML-based scoring · microservices · Neo4j · blockchain. Section 9 explains each.

---

## 2. Roles

**Worker-first, employers later (decided).**

| Role | Who | Account creation | Can |
|---|---|---|---|
| **WORKER** | Apprentice or tradesperson | Admin provisions **(call)**, so nobody self-declares as skilled | Submit evidence, see their own skill card, accept and complete their own bookings (Phase 3), share their passport |
| **MENTOR** | Senior tradesperson in the same trade | Admin provisions | Assess evidence assigned to them, capture evidence on a worker's behalf (assisted mode) |
| **CUSTOMER** | Household or small business | Self-registers (existing) | Book, cancel own bookings, review completed jobs |
| **ASSESSOR** | Runs the blinded practical tests | Admin provisions **(call)** | Record practical-test results. Cannot see VCIs |
| **ADMIN** | Pilot coordinator | Env-seeded (existing) | Provision accounts, manage trades/tasks, assign mentors, export data |
| **EMPLOYER** | Contractor or business hiring | Phase 5 | Post jobs, shortlist by verified skill |

A user has **exactly one role (call)**. A mentor who also takes bookings gets a second account. This keeps the authorization rules simple, and audit lines stay unambiguous.

### 2.1 Worker login without email (call)

Most apprentices have a phone number, not an email, and many share phones. So workers log in with **phone number + 6-digit PIN**, which the admin sets at onboarding. Lockout comes from the existing rate limiter plus a per-account counter (5 failures → 15-minute lock). SMS OTP is better, but it needs a paid SMS gateway and DLT registration, so it is deferred to Phase 4. Customers keep email and password.

### 2.2 Evidence capture: own phone and assisted (call; the smartphone question was left open)

Both modes are supported, because the cohort will be mixed:

- **Self capture:** the worker photographs their work in the PWA.
- **Assisted capture:** a mentor or coordinator captures on the worker's behalf. The evidence is flagged `ASSISTED`.

**Trust rule:** whoever captured a piece of evidence may never assess it. Each worker also has a **supervising mentor**, who may not be the sole assessor of that worker's evidence (see 4.3). The design rests on this rule, because in Indian apprenticeship the person teaching you is usually the person vouching for you.

---

## 3. Approaches considered

| | Approach | Trade-off | Verdict |
|---|---|---|---|
| **A** | **Modular monolith grown from HandymanHub.** One Spring Boot app, one MySQL database, package-per-module with enforced boundaries | Fastest to a pilot; one deploy; transactions across modules are trivial; reuses ~80 tests and the hardened security. Risk: modules leak into each other unless boundaries are enforced | **Chosen (call)** |
| B | Two services: HandymanHub (marketplace) + a new HunarSetu service (competency), talking over REST or Kafka | Looks impressive on a resume, but it doubles deploys, auth and CI for a team of students, and turns "booking completed → evidence" into a distributed-consistency problem before there is a single user | Rejected: complexity with no pilot benefit |
| C | Fresh rewrite as `com.hunarsetu` on Java 21 | Clean names, but it throws away tested, hardened code and repeats every bug PR #1 fixed | Rejected |

Approach A, plus **Spring Modulith** to verify module boundaries in a test, gives the separation of B without its operational cost. Section 8 says when splitting would become justified, so the decision can be defended in an interview.

---

## 4. Domain design

### 4.1 Modules

```
com.handymanhub            (package rename to com.hunarsetu deferred; see 10)
├── identity     users, roles, PIN/password login, JWT, refresh tokens, consent
├── catalogue    trades, tasks (difficulty 1–5, NOS/QP code), rubrics
├── marketplace  workers' public profile, bookings, reviews, contractors   ← existing code
├── evidence     evidence items, media, upload, offline idempotency
├── assessment   mentor assignments, assessments, conflict-of-interest rules
├── scoring      VCI computation, bias correction, explanations
├── pilot        practical tests (blinded), cohort, data export
├── passport     signed public skill passport (Phase 4)
└── audit        append-only audit log, read by everyone, written via one API
```

**Rule:** modules talk through each other's service interfaces or through Spring application events, never through each other's repositories. A Spring Modulith `ApplicationModules.verify()` test enforces this in CI.

**Events (in-process, Phase 1–3):** `BookingCompleted` → evidence creates a draft evidence item. `EvidenceSubmitted` → assessment assigns mentors. `AssessmentRecorded` → audit. Scores are not event-driven; they are recomputed (4.5).

### 4.2 Data model (new tables; Flyway V16+)

```
users                 + role in (CUSTOMER, WORKER, MENTOR, ASSESSOR, ADMIN), phone, pin_hash, failed_logins, locked_until
worker_profiles       id, user_id FK UNIQUE, worker_id FK→workers UNIQUE, supervising_mentor_id FK, district, preferred_language
mentor_profiles       id, user_id FK UNIQUE, trade_id FK, years_experience
trades                id, code, name_en, name_hi
tasks                 id, trade_id FK, code, name_en, name_hi, difficulty 1–5, nos_code NULL, rubric_json, safety_critical bool
evidence              id UUID (client-generated), worker_id, task_id, booking_id NULL, capture_mode (SELF|ASSISTED),
                      captured_by_user_id, device_captured_at, server_received_at, note, status, version
evidence_media        id, evidence_id FK, object_key, sha256 CHAR(64), mime, bytes, width, height; UNIQUE(evidence_id, sha256)
assessment_assignments id, evidence_id, mentor_id, assigned_at, due_at, reason (PRIMARY|SECOND_RATER|AUDIT); UNIQUE(evidence_id, mentor_id)
assessments           id, evidence_id, mentor_id, decision (APPROVED|REJECTED|NEEDS_MORE), rating 1–5, confidence 1–5,
                      rubric_scores_json, comment, supersedes_id NULL, created_at   -- immutable once written; one live row per (evidence, mentor)
practical_tests       id, worker_id, task_id, assessor_id, score 0–100, conducted_at, notes
consents              id, worker_user_id, version, language, method (SELF|WITNESSED), witness_user_id, given_at, withdrawn_at
audit_events          id BIGINT, at, actor_user_id, action, entity_type, entity_id, details_json   -- INSERT only
```

Key decisions, all **(call)**:

- **Workers get a real FK to users.** This replaces the email-matching link that the README lists as a limitation. `worker_profiles` links the existing `workers` row (the marketplace listing) to the login.
- **The evidence ID is a client-generated UUID.** The phone creates the ID before it uploads. `PUT /evidence/{id}` is idempotent: a retry after a dropped connection finds the row and returns it instead of creating a duplicate. This is the main defence against offline double-submits.
- **Assessments are immutable.** A mentor who changes their mind writes a new assessment with `supersedes_id`; it doesn't update the old one. Scoring uses the latest non-superseded assessment per mentor.
- **`practical_tests` is readable only by ADMIN and ASSESSOR.** Mentors and workers can never see it; otherwise the test isn't blinded. A dedicated authorization test protects this.
- **Audit log:** an append-only table, written through one `AuditService.record(...)` method. In production the MySQL user is granted INSERT and SELECT on `audit_events` but not UPDATE or DELETE, so the code can't quietly rewrite history.

### 4.3 Assignment and conflict-of-interest rules

When evidence is submitted:

1. Mentors in the same trade are eligible, **except** the evidence's capturer and any mentor already assigned to it.
2. If the worker's supervising mentor is eligible, they may be the primary assessor. A **second, independent rater** is then always assigned: the eligible mentor with the fewest open assignments.
3. Separately, a random **20% sample** of all evidence gets a second rater regardless of rule 2. This produces the overlap that bias correction (4.6) needs.
4. If fewer than two mentors are eligible, the item is assigned to the one available and flagged `SINGLE_RATER` in admin reports. With 5–8 mentors in a trade this should be rare.
5. The evidence is not counted in the VCI until every assigned rater has assessed it, or 7 days have passed. After that, the score counts only the assessments that exist, and the item is flagged in admin reports.

The assignment picks "fewest open assignments" under a row lock on the mentor profiles of the trade. That is the same `SELECT … FOR UPDATE` + `READ_COMMITTED` pattern as the double-booking fix, so two submissions at once can't both pick the same mentor and leave another idle.

### 4.4 Evidence integrity

- **Uploads:** the phone asks for a presigned URL, `POST /evidence/{id}/media-uploads`, and uploads directly to S3-compatible object storage. Cloudflare R2 is the call: no egress fees, and its host is reachable from this environment. The API server then never streams images.
- **After upload:** the server fetches the object, computes the **SHA-256**, checks the MIME type from the file's actual bytes, strips EXIF location data (for privacy), and records the hash. An identical photo already submitted for a *different* worker raises a flag, which catches recycled photos.
- **Timestamps:** `server_received_at` is authoritative. `device_captured_at` is kept for display only, because a phone clock can be set to anything.
- **Limits:** at most 4 photos per item and 2 MB each after client compression. JPEG and WebP only in Phase 1; short video is Phase 4.

### 4.5 Scoring: VCI v2 (call; fixes the Phase-I formula)

The Phase-I formula, `Σ(w·r·recency·conf) / Σ(w)`, has four flaws found in review:

1. Recency appears only in the numerator, so old *good* evidence **lowers** the score instead of just counting less.
2. Confidence works the same way: a careful mentor who says "I'm 3/5 sure this is excellent" lowers the worker's score.
3. One piece of evidence at 5/5 scores 100%, the same as fifty pieces. The formula ignores volume.
4. A customer testimonial can outweigh a mentor.

**v2, computed per (worker, task):**

```
weight(e)     = difficulty(task) × recency(e) × confidence(e)        recency = 0.5 ^ (ageDays / halfLife), halfLife = 365 (call)
rating(e)     = (r − 1) / 4, where r = mean of the latest bias-corrected ratings from each rater of e   (Phase 1: raw; Phase 2: corrected, see 4.6)
confidence(e) = mean rater confidence / 5                              (0.2 … 1.0)

taskScore     = (Σ weight·rating + k·prior) / (Σ weight + k)          k = 2, prior = 0.5 (call)
strength      = n_eff = (Σ weight)² / Σ weight²                       "how much independent evidence there is"
```

- Recency and confidence are now **weights**, appearing in both the numerator and the denominator. Old or uncertain evidence counts *less*; it no longer counts as *worse*.
- The **prior with k pseudo-observations** pulls thin evidence towards 50%. One 5/5 item on a difficulty-3 task, fully confident and new (weight 3), scores (3·1 + 2·0.5) / (3 + 2) = **0.80**, not 1.0. The score moves towards the true rating as evidence accumulates.
- **Which evidence counts:** only items whose assessments are all `APPROVED`, or whose 7-day window has passed with at least one `APPROVED`. `REJECTED` means *not valid evidence* (wrong task, unclear photo, not the worker's work), so it is excluded, not scored as zero. Poor-quality work is expressed through a low rating. `NEEDS_MORE` is excluded until it is resubmitted. This is Bayesian shrinkage, which can be explained in one sentence in an interview.
- **Strength** (effective sample size) is shown next to every score as a separate measure. A level is only shown when `n_eff ≥ 3`; below that, the card says "not enough evidence yet".
- **Trade level** = difficulty-weighted mean of the task scores, using only tasks with `n_eff ≥ 3`. A **safety-critical** task with taskScore < 0.5 caps the trade level at "Supervised only". A brilliant electrician who can't earth a circuit safely is not ready to work alone.
- **Customer ratings are not in the VCI.** They are shown as a separate star rating. A happy customer is not proof of safe wiring.
- **Reproducibility:** scores are computed from stored rows on demand, as in Phase I. The response includes `formulaVersion: "vci-2"` and every term per evidence item, so the explanation is the computation itself. A golden-file test pins the output for a fixed dataset, so any change to the formula is deliberate and visible in review.

This replaces the "event-sourced double-entry ledger" from the Phase-I report **(call)**. The VCI is a pure function of immutable assessments plus the audit log. Double-entry accounting is for money moving between accounts; a score doesn't need it, and it would add a whole subsystem without making anything more reproducible.

### 4.6 Mentor bias correction (Phase 2)

On evidence with two or more raters, the **leniency** of mentor *m* is the mean of (their rating − the mean of the other raters' ratings). Because a pool of 5–8 mentors has few overlaps, the estimate is **shrunk by sample size**: `leniency_m × n_m / (n_m + 5)`. A mentor with two co-rated items barely moves; one with forty is corrected almost fully. The corrected rating is the raw rating minus the shrunk leniency, clamped to 1–5. The bias correction is recomputed nightly and versioned (`biasModel: "dev-shrink-1"`).

Collusion check (report only, no automatic action): flag a mentor–worker pair where that mentor's ratings for that worker exceed the second raters' by more than 1 point on average across 5 or more items.

### 4.7 Booking → evidence (Phase 3)

When a booking reaches `COMPLETED`, the worker is prompted to attach photos, which creates draft evidence linked to `booking_id`. The customer is **not** asked to rate the skill, only the service. Workers can mark their own bookings `IN_PROGRESS` and `COMPLETED`; today only an admin can.

**Amendment (2026-12-30): there is no `BookingCompleted` event, and no draft is made for the worker.**
- A `COMPLETED` booking is offered to its worker for 30 days, by server time from `completed_at`.
- The worker attaches photos through `PUT /evidence/{uuid}` with `bookingId`. They choose a task in the trade of the booking's skill (an admin links skills to trades) and tick that the customer agreed to the photos; the server stores when.
- One booking has at most one evidence item. A draft that was never submitted is replaced by the next attach. A booking's id never appears in mentor views or exports, and withdrawal removes it from the evidence.
- The pilot server has this off (`app.booking-evidence.enabled: false`).

---

## 5. Product surface

### 5.1 Worker (PWA, Hindi-first)

```
┌──────────────────────────┐
│ नमस्ते, रमेश             │
│ ⚡ बिजली मिस्त्री  ·  Level 2 │   Skill card: trade, level, strength
│ ▓▓▓▓▓▓▓░░░  7 कामों के सबूत │
│                          │
│ [ 📷  नया काम दिखाएँ ]     │   one big button → pick task (icons) → photos → note (voice later)
│                          │
│ ⏳ 2 भेजे जा रहे हैं (offline)│   queued uploads, retried automatically
│ ✅ स्विचबोर्ड वायरिंग  4/5   │   per-task results with mentor comment
│ ↩️ अर्थिंग  — और सबूत चाहिए │
└──────────────────────────┘
```

- **Tech (call):** the existing Next.js frontend with `next-pwa`. A service worker plus an **IndexedDB outbox** queues evidence offline and sends it when connectivity returns, using the client-generated UUID, so retries are safe. Images are compressed in the browser to about 1600px and quality 0.7 (≈300 KB). Strings use `next-intl` in Hindi and English, with large icons on every action.
- **Budget:** usable on a ₹7,000 Android phone over 3G. First load under 300 KB of JS on worker routes, which means lazy-loading the current 3D, cursor and map components for the customer routes only.

### 5.2 Mentor

A review queue sorted by due date. For each item: the photos, the task's rubric checklist, a rating (1–5) and confidence (1–5), and approve / reject / ask for more. Mentors see whether evidence was assisted, and never see other raters' scores before submitting their own. Assisted capture is in the same app.

### 5.3 Customer (existing, extended)

Search shows the **verified level + strength** and the **customer stars** side by side. The booking and review flows are unchanged.

### 5.4 Admin / pilot coordinator

Onboard a worker (create the account, set the PIN, record consent with a witness), assign a supervising mentor, manage trades/tasks/rubrics, view the assessment backlog and overdue items, and export data.

### 5.5 Public passport (Phase 4)

`/p/{token}` is a read-only page reached from a QR code on the worker's phone. It shows trades, levels, strength, evidence counts and dates, and no photos unless the worker opts in. It's signed as a JWS with an Ed25519 key, so anyone can verify that HunarSetu issued it and it wasn't edited. The worker can revoke the token. The page always carries the "experimental, not a certification" label until validation is published.

---

## 6. API sketch (all under `/api/v1`)

| Method & path | Who | Notes |
|---|---|---|
| `POST /auth/worker-login` | public | phone + PIN; rate limited; lockout |
| `GET /me/skill-card` | WORKER | own scores only |
| `PUT /evidence/{uuid}` | WORKER, MENTOR (assisted) | idempotent create; 409 if same UUID with different content |
| `POST /evidence/{uuid}/media-uploads` | capturer | returns presigned PUT URL |
| `POST /evidence/{uuid}/submit` | capturer | finalises; verifies hashes; triggers assignment |
| `GET /assessments/queue` | MENTOR | own assignments only |
| `POST /evidence/{uuid}/assessments` | assigned MENTOR | 403 if not assigned or is the capturer; 409 if already assessed |
| `GET /workers/{id}/competency` | owner, ADMIN, MENTOR(same trade) | full explanation, formula version |
| `POST /pilot/practical-tests` | ASSESSOR | — |
| `GET /pilot/export` | ADMIN | CSV/Parquet, pseudonymised IDs (see 7.2) |
| `POST /admin/workers` | ADMIN | provisions user + profile + consent |
| `GET /passport/{token}` | public | Phase 4 |

Errors use the existing JSON shape and `GlobalExceptionHandler`. Each new endpoint gets MockMvc authorization tests plus at least one real-HTTP test, the lesson from the 403-as-401 bug.

---

## 7. Cross-cutting concerns

### 7.1 Security

- Builds on PR #1: required JWT secret, object-level checks, admin-only catalogue, rate limiter on the remote address.
- Shorten the access token from 24h to **15 minutes** and keep the existing rotating refresh tokens. Shared phones make long-lived tokens risky.
- Every evidence and assessment endpoint checks object ownership in the service layer, using the `Ownership` helper pattern.
- Presigned URLs expire after 5 minutes and are bound to an object key the server generates.
- Secrets live only in environment variables. Rotate the leaked fallback key (from the PR #1 notes).

### 7.2 Privacy: DPDP Act 2023 (call: comply by design, not by paperwork)

- **Consent:** recorded per worker, versioned, in their language, and witnessed for workers who can't read the consent text. No evidence can be submitted without active consent.
- **Purpose:** skill assessment and the pilot study only. No selling and no advertising.
- **Minimisation:** EXIF location is stripped and only the district is stored, never exact coordinates.
- **Withdrawal:** media objects are deleted, evidence rows are pseudonymised, and the audit rows remain but with the actor ID replaced by an irreversible hash.
- **Export:** pseudonymised (HMAC of the worker ID with a key held only by the admin), so the analysis dataset can't be re-identified on its own.
- **Ethics:** have the faculty supervisor confirm whether the institution's ethics committee must approve a study with real participants **before onboarding anyone**. This is a process item, not code, and only the owner can do it.

### 7.3 Reliability and operations

- **Flyway on every profile, including production.** Today the deployed profiles use `ddl-auto: update`, a README limitation; pilot data must not depend on Hibernate guessing schema changes.
- **One production environment for the pilot (call):** the app on Railway (already used), managed MySQL with **daily automated backups and a restore test before onboarding**, R2 for media, and the frontend on Vercel with the Production Branch fixed (see PR #1 comment).
- **Observability:** the existing correlation-ID filter, Actuator health, structured JSON logs, plus an uptime check that alerts the coordinator. A weekly admin report covers the backlog, overdue assessments and failed uploads.
- **Runbook:** one page covering restoring the database, rotating secrets, resetting a worker's PIN, and what to do if a phone is lost.

### 7.4 Testing

- **Unit:** scoring (golden file, edge cases: zero evidence, all rejected, single item, safety cap), bias correction, conflict-of-interest rules.
- **Integration:** every authorization rule (the matrix in section 6), idempotent `PUT` under retry, concurrent assignment, practical tests invisible to mentors.
- **Real HTTP:** login, upload, submit, assess, on MySQL in CI (existing job).
- **Architecture:** Spring Modulith verify.
- **Frontend:** Playwright run of the offline flow (go offline → capture → go online → one evidence row).

---

## 8. Phases

Durations are relative. Map them onto the EPICS calendar once the review dates are known.

| Phase | Weeks | Deliverable | Exit criterion |
|---|---|---|---|
| **0. Foundation** | 1–2 | Merge PR #1. Flyway on all profiles. Module packages + Modulith test. Roles WORKER/MENTOR/ASSESSOR. Worker↔user FK. Trades/tasks/rubrics for the pilot trade. Access token to 15 min. | CI green; no `ddl-auto: update` anywhere |
| **1. Pilot MVP** | 3–8 | Worker PIN login. Evidence with uploads, hashing, idempotency. Assignment + conflict rules. Mentor review UI. VCI v2 + explanation. Consent. Hindi PWA with offline outbox. Practical tests (blinded). Export. Audit log. Backups. | A dry run with 2 mentors and 5 volunteer workers for 1 week, with zero lost or duplicated evidence |
| **2. Pilot run** | 9–18 | Onboard 5–8 mentors and 15–25 apprentices. Bias correction (4.6). Weekly ops report. Blinded practical tests at the end. Analysis notebook: Spearman ρ with bootstrap CI, inter-rater agreement (weighted κ). | Report written with the real result, whatever it is |
| **3. Marketplace merge** | 19–24 | Workers manage their own bookings. Booking → evidence. Search shows verified level + stars. Contractor overlap fix (README limitation). | A completed booking produces assessable evidence end-to-end |
| **4. Passport & reach** | 25–32 | Signed passport + QR + public page. Real NOS/QP codes for the pilot trade. SMS OTP. Short video evidence. Voice notes. | Third party verifies a passport signature offline |
| **5. Employers** | 33–40 | EMPLOYER role. Job posts with required task levels. Shortlist by verified level. Worker consents per application to share their passport. | One real employer uses it in the pilot district |
| **6. Scale & integrations** | later | Read-only e-Shram/NCS linking **only if official API access is granted** (it may not be). Redis rate limiting for multiple instances. Transactional outbox + a message broker *if* a second service appears. Second trade/district. | Driven by real load or partner needs, not by the roadmap |

---

## 9. Deliberately not doing, and why

- **Neo4j competency graph (report defers it to Phase II):** dropped. Trade → task → evidence → assessment is a shallow tree that MySQL joins handle easily. A graph database earns its place with deep, variable-length traversals, and there are none here. Adding it means a second datastore to back up, secure and keep consistent, during a pilot.
- **Microservices / Kafka now:** one team, one database, a few hundred requests a day. Section 3 says when this would change.
- **ML scoring:** 25 apprentices is far too little data to train on, and the report's own strength is that the score is explainable. Phase 2 *measures* whether the rule-based score works; ML would be a hypothesis for after that.
- **Payments:** this brings RBI and payment-aggregator rules and fraud handling. It isn't needed to answer the pilot's question.
- **Native apps:** the PWA covers camera, offline use and home-screen install on Android, at a fraction of the cost.

---

## 10. Left to the builder

- Package rename `com.handymanhub` → `com.hunarsetu`, and the repository rename: do it in one commit at the start of Phase 0, or never. Not halfway through.
- Exact rubric content per task: written with the pilot mentors.
- UI visual design within the constraints of 5.1 (icon-first, Hindi, low bandwidth).
- The SMS provider choice in Phase 4.
- Whether the analysis notebook is Python or R.

## 11. Risks

| Risk | Mitigation |
|---|---|
| Mentors don't assess on time | 72h due date, a WhatsApp reminder sent manually by the coordinator in Phase 1, a backlog report, a small honorarium (pilot budget question for the owner) |
| Apprentices drop out | Assisted capture; fortnightly coordinator visits |
| Evidence is staged or recycled | Server timestamps, hash duplicate check, second raters, practical tests as ground truth |
| The result shows no correlation | Report it. A null result on a well-run pilot is publishable and still a strong project |
| The team's time runs out | Phases 0–2 are the EPICS deliverable; 3+ are optional |
