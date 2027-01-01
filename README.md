# HandymanHub API

[![CI](https://github.com/shresthbhargava/handymanhub/actions/workflows/ci.yml/badge.svg)](https://github.com/shresthbhargava/handymanhub/actions/workflows/ci.yml)

A Spring Boot REST API that connects customers with local blue-collar workers (electricians, plumbers, carpenters, masons, painters) and contractor teams.

Built as part of the InternSpark backend engineering program. It is a portfolio project with a live demo, not a production service; see [Known limitations](#known-limitations).

---

## What it does

Finding reliable skilled workers in India still happens mostly by word of mouth. This API lets:

- Customers search workers by **trade skill + pincode**
- Customers book an **individual worker** or a **verified contractor team** for single- or multi-day jobs
- Bookings move through a **validated lifecycle** (`PENDING → CONFIRMED → IN_PROGRESS → COMPLETED`, or `CANCELLED`)
- Customers **review** a worker only after their own booking is completed

It also holds the backend of the **HunarSetu pilot** (Phase 1A): workers photograph their tasks, mentors assess them, and each worker gets a skill score that explains itself. Workers consent before anything is recorded and can withdraw. Phase 1B adds the pilot's app in [`frontend/`](#the-pilot-app-frontend), a Hindi-first web app that keeps captured work safe on the phone while offline. Operating it: [docs/runbook.md](docs/runbook.md).

---

## Tech stack

| Layer | Technology |
|---|---|
| Language | Java 17 |
| Framework | Spring Boot 3.3.6 |
| Security | Spring Security, JWT (JJWT 0.12.7), BCrypt |
| Database | MySQL 8 (Flyway migrations, 30 so far) |
| ORM | Spring Data JPA / Hibernate |
| Testing | JUnit 5, Mockito, MockMvc, H2 + real MySQL in CI |
| Frontend | Next.js 16 static export, React 19, TypeScript, next-intl, IndexedDB (`idb`) |
| CI | GitHub Actions: H2, MySQL 8.4, frontend checks, frontend end-to-end |
| Containers | Docker, Docker Compose |
| API docs | SpringDoc OpenAPI (Swagger UI) |

---

## Architecture

```
Controller → Service → Repository → MySQL
    ↑            ↑
   DTOs     Business rules + authorization
```

- **Controller**: HTTP handling, validation, DTO mapping, resolves the logged-in user
- **Service**: business rules, transactions, object-level authorization
- **Repository**: Spring Data JPA with custom JPQL (fetch joins to avoid N+1 on lists)
- **Security filters**: `RateLimitFilter` → `JwtFilter` → Spring Security rules

---

## Security model

**Authentication**
- `POST /auth/register` always creates a `CUSTOMER`. There is no public path to `ADMIN`.
- Access token: HS256 JWT, 15 minutes by default (`JWT_EXPIRATION`). Consent withdrawal refuses it at once.
- Refresh token: random value, stored only as a SHA-256 hash, 7 days, **rotated on every use** and revocable on logout.
- `JWT_SECRET` is required. The app refuses to start without a hex key of at least 256 bits; there is no fallback.
- Workers, mentors and assessors log in with phone and a 6-digit PIN. Five wrong PINs lock the account for 15 minutes. The coordinator creates these accounts.
- Photos go straight from the phone to storage through 5-minute upload URLs. At submit the server checks them, strips their metadata and hashes them.

**Secrets and settings** (environment variables):

| Variable | Needed | What it does |
|---|---|---|
| `JWT_SECRET` | Required | Signs access tokens. |
| `JWT_EXPIRATION` | Optional | Access token lifetime in milliseconds. Defaults to `900000` (15 minutes). |
| `APP_CORS_ALLOWED_ORIGINS` | For a web frontend | Comma-separated exact origins that may call the API from a browser. Defaults to `http://localhost:3000`. |
| `AUDIT_PSEUDONYM_KEY` | Required | Keys the pseudonym that stands in for a worker's id in the audit log; the app refuses to start without it. Keep it stable. |
| `PILOT_EXPORT_KEY` | For the research export | Keys the export's pseudonyms. Without it the export answers 503 and everything else works. Generate with `openssl rand -hex 32` and keep it for the whole study: changing it changes every pseudonym. |
| `PASSPORT_SIGNING_KEY` | For skill passports | The Ed25519 signing key, base64 PKCS#8 (generate it as in [docs/runbook.md](docs/runbook.md#passport-keys)). Never logged; keep it in the password manager. Without it, or with the public RFC 8032 test key, issuing a passport answers 503 and everything else works. Passports are off on the pilot server (`pilot` profile) anyway. |
| `PASSPORT_PUBLIC_KEY` | With `PASSPORT_SIGNING_KEY` | Its public key, base64 X.509 SPKI (JDK 17 cannot derive it). Published at `/api/v1/passport/keys`. Rotation and retired keys (`PASSPORT_RETIRED_PUBLIC_KEY`, `PASSPORT_RETIRED_NOT_AFTER`): [docs/runbook.md](docs/runbook.md#passport-keys). |
| `MEDIA_S3_PUBLIC_ENDPOINT` (`media.s3.public-endpoint`) | Optional | Where phones reach the photo store, when that differs from `MEDIA_S3_ENDPOINT` (a self-hosted store behind a proxy, as in the home set-up). Presigned links use it; the backend itself keeps using `MEDIA_S3_ENDPOINT`. |
| `MEDIA_STORE` (`media.store`) | Optional | `memory` (default; photos are lost on restart) or `s3`. The `vm` and `railway` host profiles set `s3`; the `prod` demo keeps `memory`. |
| `MEDIA_S3_ENDPOINT`, `MEDIA_S3_BUCKET`, `MEDIA_S3_ACCESS_KEY_ID`, `MEDIA_S3_SECRET_ACCESS_KEY` | With `s3` | The S3-compatible bucket (Cloudflare R2). Without an endpoint and bucket the app refuses to start. |
| `MEDIA_S3_REGION` | Optional | Defaults to `auto`, as R2 expects. |

**Authorization.** Logging in is not the same as being allowed:

| Resource | Rule |
|---|---|
| Skills, workers, verified contractors, trades and tasks (GET) | Public |
| Skills, workers, contractors (POST/PUT/PATCH/DELETE) | `ADMIN` |
| `/customers/**` | `ADMIN` (contains other people's contact details) |
| Create booking | Only for your own customer profile |
| Read / list bookings | Customers see only their own; admins see all |
| Booking status | Admin moves the lifecycle; a customer may only cancel their own; a worker accepts, declines, starts and completes their own under `/me/bookings` |
| Worker booking history | `ADMIN` (contains customer addresses) |
| Review | Only the customer who made the (completed) booking |

A customer login is linked to its customer profile by email. That rule is in one place (`security/Ownership.java`) so it can be replaced by a foreign key later.

**Abuse protection**
- Login, PIN login, register and refresh are rate limited per client IP (default 5 requests per 15 minutes).
- The client IP comes from the connection. Behind a proxy, Tomcat's `RemoteIpValve` (`server.forward-headers-strategy: native`) resolves it and trusts only private-range proxy hops, so a spoofed `X-Forwarded-For` cannot bypass the limit.
- Expired or tampered tokens are treated as anonymous: public endpoints keep working, protected ones return a JSON 401.

---

## Preventing double bookings

A worker or a contractor (one crew) can never be given two overlapping bookings, even when requests arrive at the same moment.

1. `create()` locks the worker's or the contractor's row (`SELECT … FOR UPDATE`). Requests for the same one queue up; requests for different ones don't block each other. Every status change locks the booking's row in the same way, so a customer's cancel and a worker's start can't both win.
2. The method runs at `READ COMMITTED`, so after waiting on the lock the overlap check sees the booking the previous request just committed. With the lock alone, MySQL's default `REPEATABLE READ` reads an older snapshot: in testing, 8 concurrent requests still produced 8 bookings.
3. It compares date ranges, not just start dates. Bookings overlap when `start1 ≤ end2` and `end1 ≥ start2`, so a 3-day job on the 10th blocks the 11th.

An overlapping booking is answered 409, for a worker and a contractor alike, as is cancelling a booking that can no longer be cancelled.

`BookingConcurrencyIntegrationTest` fires 8 parallel requests for the same slot and asserts exactly one succeeds. The race only reproduces on MySQL, which is why CI runs a MySQL job.

---

## API endpoints

| Method | Endpoint | Access |
|---|---|---|
| POST | `/api/v1/auth/register` · `/login` · `/refresh` | Public (rate limited) |
| POST | `/api/v1/auth/pin-login` | Public (rate limited); phone + PIN for workers, mentors and assessors |
| POST | `/api/v1/auth/logout` | Authenticated |
| GET | `/api/v1/skills` · `/skills/{id}` · `/skills/category/{c}` | Public |
| GET | `/api/v1/workers` · `/workers/{id}` · `/workers/search?skillId=&pincode=` | Public |
| GET | `/api/v1/workers/{id}/skills` · `/workers/{id}/rating` | Public |
| GET | `/api/v1/contractors/verified` | Public |
| GET | `/api/v1/reviews/worker/{workerId}` | Public |
| GET | `/api/v1/trades` · `/trades/{code}/tasks` | Public |
| POST/PUT/PATCH/DELETE | `/api/v1/skills/**`, `/workers/**`, `/contractors/**` | Admin |
| * | `/api/v1/customers/**`, `/api/v1/admin/**` | Admin |
| GET | `/api/v1/bookings` · `/bookings/{id}` · `/bookings/customer/{id}` | Owner or admin |
| POST | `/api/v1/bookings` | Customer (own profile) |
| PATCH | `/api/v1/bookings/{id}/status` · `/bookings/{id}/cancel` | See rules above |
| GET | `/api/v1/bookings/worker/{workerId}` | Admin |
| GET | `/api/v1/me/bookings` | Worker (their own) |
| POST | `/api/v1/me/bookings/{id}/status` | Worker (their own): PENDING → CONFIRMED or CANCELLED, CONFIRMED → IN_PROGRESS (from the scheduled date), IN_PROGRESS → COMPLETED |
| POST | `/api/v1/reviews` | Booking's customer |

**On the pilot server (the `pilot` profile, e.g. `SPRING_PROFILES_ACTIVE=vm,pilot`) the marketplace is closed:** every "Public" `GET`/`HEAD` of `/skills/**`, `/workers/**`, `/contractors/verified` and `/reviews/**` above is admin-only, every method of `/bookings/**` and `/reviews/**` is admin-only (`/me/bookings` stays open to a worker, for their own bookings only), and `POST /api/v1/auth/register` answers 403 "Registration is closed" (accounts are made by an admin). `/trades/**` and `/consent/current` stay public. See [docs/runbook.md](docs/runbook.md#real-participants-only-on-a-pilot-deployment).

### HunarSetu pilot endpoints

| Method | Endpoint | Access |
|---|---|---|
| GET | `/api/v1/consent/current` | Public; the consent wording in force |
| POST | `/api/v1/admin/mentors` · `/admin/assessors` · `/admin/workers` | Admin; creates the account (a worker with consent) |
| GET | `/api/v1/me/profile` | Authenticated; the caller's own profile |
| GET | `/api/v1/pilot/workers` | Admin, assessor or mentor; workers who haven't withdrawn, without phone or scores |
| GET | `/api/v1/admin/mentors` | Admin |
| PUT | `/api/v1/admin/workers/{workerProfileId}/supervisor` | Admin |
| POST | `/api/v1/admin/users/{userId}/pin` | Admin; PIN reset |
| POST | `/api/v1/admin/trades` · `/admin/trades/{code}/tasks` | Admin |
| PUT | `/api/v1/admin/tasks/{taskId}` | Admin |
| PUT | `/api/v1/evidence/{id}` | Worker (own) or mentor (assisted, in their trade); safe to retry |
| POST | `/api/v1/evidence/{id}/media-uploads` · `/evidence/{id}/submit` | Whoever captured the item; safe to retry |
| GET | `/api/v1/evidence/{id}` | Its capturer, its worker, or admin |
| GET | `/api/v1/assessments/queue` | Mentor; their own open assignments |
| POST | `/api/v1/evidence/{id}/assessments` | Assigned mentor, never the capturer |
| GET | `/api/v1/me/evidence` · `/me/skill-card` | Worker |
| GET | `/api/v1/workers/{workerId}/competency` | That worker or an admin; not mentors, who must not see other raters' ratings |
| GET | `/api/v1/admin/assessment-backlog` | Admin |
| POST | `/api/v1/pilot/practical-tests` | Assessor; needs `listId`, the trade's current practical-test list, with the task on it |
| GET | `/api/v1/pilot/practical-tests?workerProfileId=` | Admin or assessor |
| GET | `/api/v1/pilot/practical-test-lists?tradeId=` · `/pilot/practical-test-lists/current` | Admin or assessor; not workers or mentors |
| POST | `/api/v1/admin/practical-test-lists` · `/admin/practical-test-lists/{id}/freeze` | Admin; one draft per trade; freezing over tests under the current list needs `confirm` and a `reason` |
| PUT | `/api/v1/admin/practical-test-lists/{id}/tasks` | Admin; a draft only |
| GET | `/api/v1/pilot/export/competency.csv` · `/pilot/export/ratings.csv` · `/pilot/export/bias_model.csv` | Admin; pseudonymised |
| GET | `/api/v1/me/consent` | Worker; `activeVersion`, `currentVersion`, `upToDate` |
| POST | `/api/v1/me/consent` | Worker; agrees to the current version (`{"version","language"}`): 201, or 200 if already on it |
| POST | `/api/v1/admin/workers/{workerProfileId}/consent` | Admin; records a worker's witnessed agreement to the current version (`{"version","language","method":"WITNESSED","witnessUserId"}`) |
| POST | `/api/v1/admin/workers/{workerProfileId}/consent-withdrawal` | Admin; irreversible |
| POST | `/api/v1/me/passport` | Worker; issues a signed skill passport (`{"name":"FULL"}` or `"FIRST"`), earlier ones stop being current |
| POST | `/api/v1/me/passport/revoke` | Worker; their passports stop being current |
| POST | `/api/v1/admin/workers/{workerProfileId}/passports/revoke` | Admin; that worker's passports stop being current (a lost phone) |
| POST | `/api/v1/passport/status` | Public; `{"pid":"…"}` answers only `current` or `not_current`; rate-limited, not logged |
| GET | `/api/v1/passport/keys` | Public; the public keys that verify passports, cached for a day |

- **Rubrics:** `GET /trades/{code}/tasks` returns each task's `rubricJson`. A `PUT /admin/tasks/{taskId}` without `rubricJson` keeps the stored rubric; `"[]"` clears it.
- **Passports:** every passport endpoint answers 404 where `app.passport.enabled` is false, as on the pilot server (`pilot` profile). `POST /me/passport` answers 409 `consentDoesNotCoverPassports` unless the worker's active consent version is listed in `app.passport.consent-versions` (empty by default); `GET /me/bookings/attachable` and a capture with a `bookingId` answer 409 `consentDoesNotCoverBookingPhotos` the same way for `app.booking-evidence.consent-versions`.
- **Scores are experimental:** the skill card and competency responses carry `experimental: true`. A score or level is not a certification.

Interactive docs: `/swagger-ui/index.html` once the app is running.

---

## Running with Docker

Create a `.env` file (it is git-ignored):

```
MYSQL_ROOT_PASSWORD=change-me
MYSQL_DATABASE=handymanhub_db
MYSQL_USER=hman_user
MYSQL_PASSWORD=change-me
JWT_SECRET=<output of: openssl rand -hex 32>
# Required. Keep it stable: changing it unlinks old audit rows from new ones
AUDIT_PSEUDONYM_KEY=<output of: openssl rand -hex 32>
# Optional: needed only for the pilot research export
PILOT_EXPORT_KEY=<output of: openssl rand -hex 32>
# Optional: creates an admin on first start with an empty database
ADMIN_EMAIL=you@example.com
ADMIN_PASSWORD=<a long random password>
```

```bash
docker compose up
```

Compose keeps uploaded photos in memory (it passes no `MEDIA_*` variables to the app).

Compose starts MySQL, runs the Flyway migrations (which seed sample skills, workers, contractors and customers), and serves the API on port 8081.

```bash
curl http://localhost:8081/api/v1/skills
```

## Running locally (without Docker)

Requires Java 17+ and MySQL 8+.

```sql
CREATE DATABASE handymanhub_db;
CREATE USER 'hman_user'@'localhost' IDENTIFIED BY 'choose-a-password';
GRANT ALL PRIVILEGES ON handymanhub_db.* TO 'hman_user'@'localhost';
```

```bash
export SPRING_DATASOURCE_PASSWORD=choose-a-password
export JWT_SECRET=$(openssl rand -hex 32)
export AUDIT_PSEUDONYM_KEY=choose-a-value-and-keep-it
./mvnw spring-boot:run
```

---

## Tests

```bash
./mvnw test
```

405 tests (unit and integration) run against in-memory H2; the 2 that talk to real object storage are skipped unless the `MEDIA_S3_*` variables are set. CI runs the same suite again on MySQL 8.4 with the real Flyway schema. To do that locally against a MySQL on port 3306:

```bash
SPRING_DATASOURCE_URL='jdbc:mysql://127.0.0.1:3306/hh_test?useSSL=false&allowPublicKeyRetrieval=true' \
SPRING_DATASOURCE_USERNAME=hh SPRING_DATASOURCE_PASSWORD=hh \
SPRING_DATASOURCE_DRIVER_CLASS_NAME=com.mysql.cj.jdbc.Driver \
SPRING_JPA_PROPERTIES_HIBERNATE_DIALECT=org.hibernate.dialect.MySQLDialect \
SPRING_JPA_HIBERNATE_DDL_AUTO=validate SPRING_FLYWAY_ENABLED=true \
./mvnw test
```

What's covered:
- Booking rules and the status state machine (unit)
- Object-level authorization for bookings and reviews, through the real filter chain
- Admin-only endpoints, invalid and forged tokens, rate limiting and spoofed `X-Forwarded-For`
- Overlapping, adjacent and concurrent bookings
- JWT key validation and thread safety, refresh-token rotation
- Startup seeding (no hardcoded admin, no re-seeding over Flyway data)
- The pilot: PIN lockout, onboarding and consent, photo verification, assignment and assessment rules, VCI scores, export pseudonymisation, consent withdrawal
- The whole pilot flow over real HTTP, with retried requests (`PilotFlowRealHttpIntegrationTest`)

---

## The pilot app (frontend)

`frontend/` is the HunarSetu pilot's app: a Next.js 16 **static export** (plain HTML, JS and CSS, no Next server) that talks to this API over CORS. Hindi is the default language and English the alternative. It has screens for:

- **Workers**: log in with phone and PIN, capture a task with photos, see results and the skill card.
- **Mentors**: the review queue, and assisted capture for a worker.
- **Assessors**: blinded practical tests, on the tasks of each trade's current practical-test list.
- **The coordinator** (admin, email login): onboarding, workers (PIN reset, supervisor, withdrawal, competency), the task catalogue, the practical-test lists, the assessment backlog and the research export.

Customer screens are not part of it; customers who log in see a notice. Every score or level it shows carries the label "Experimental — not a certification".

**Offline.** A hand-written service worker saves the built app on the phone at the first online visit, so the app opens with no signal afterwards. Captured work goes into an IndexedDB outbox and is sent by the open page, step by step, through the idempotent evidence endpoints: on app start, when the network returns, and every 30 seconds while something is waiting. The access token is kept only in memory and the refresh token only in IndexedDB. The assessor and admin screens are online only.

### Run, build, test

Requires Node.js 22.

```bash
cd frontend
npm ci
npm run dev          # http://localhost:3000, against the API on http://localhost:8081
npm run lint
npm run typecheck
npm test             # unit tests (Vitest)
npm run build        # next build, then scripts/build-sw.mjs writes out/sw.js
```

`npm run dev` has no service worker and no Content-Security-Policy. To try the app as it is deployed, offline included, build it and serve `out/`, e.g. `npx serve@14 out -l 3000`.

The backend's default photo store keeps photos in memory and hands out upload URLs a browser cannot use, so capture needs real object storage. The end-to-end stack below provides one (moto, an S3 stand-in).

**End-to-end tests** (Playwright, against the real backend, MySQL and moto):

```bash
scripts/e2e-stack.sh up      # MySQL 8.4 in Docker, moto on 9000, the backend jar on 8081
cd frontend && npm run e2e   # builds the app and serves out/ on 3000
scripts/e2e-stack.sh down
```

- `up` needs a running Docker daemon, Java 17+ and Python 3. It rebuilds the backend jar each time and installs moto into a virtualenv at `frontend/test-results/.venv`. Logs go to `frontend/test-results/`.
- With `E2E_EXTERNAL_MYSQL=1` it uses a MySQL already listening on 3306 instead of Docker (as described by `SPRING_DATASOURCE_URL`/`USERNAME`/`PASSWORD` if set). CI does this.
- To use a Chromium that is already installed rather than Playwright's download, set `PLAYWRIGHT_CHROMIUM_EXECUTABLE=/path/to/chromium`. Otherwise run `npx playwright install chromium` once.
- The stack's admin is `admin@e2e.local` (password in `scripts/e2e-stack.sh`); tests create their own trades, people and phone numbers. `pilot-flow.spec.ts` runs the whole pilot through the screens: onboarding, an offline capture that syncs, two mentors' approvals, the worker's result and the admin's competency page.

### Environment

All of these are read at build time; see [`frontend/.env.example`](frontend/.env.example).

| Variable | Default | What it is |
|---|---|---|
| `NEXT_PUBLIC_API_BASE_URL` | `http://localhost:8081` | The backend, no trailing slash. |
| `NEXT_PUBLIC_MEDIA_ORIGIN` | none | The origin of the backend's presigned photo URLs (for R2, `https://<account-id>.r2.cloudflarestorage.com`). It goes into the Content-Security-Policy; the build refuses to run without it for production or a non-local API. |
| `NEXT_PUBLIC_PASSPORT_ENABLED` | off | `true` shows workers "My passport"; anything else is off. Keep it off until a consent version covers passports. |
| `NEXT_PUBLIC_BOOKINGS_ENABLED` | off | `true` shows workers the "My bookings" link; anything else is off. Leave it off for the pilot. |
| `NEXT_PUBLIC_VERIFY_ORIGIN` | this page's origin (local builds only) | The production app's origin, where passport QR codes point (`<origin>/verify/#<passport>`). The build refuses to run without it for production or a non-local API. |
| `NEXT_PUBLIC_PASSPORT_KEYS` | none | Optional: the `/api/v1/passport/keys` JSON, built into `/verify/` for a phone that has never fetched the keys. |
| `NEXT_PUBLIC_PASSPORT_ALLOW_TEST_KEY` | off | Only the e2e build sets `true`: a production build otherwise ignores the public RFC 8032 test key. Never set it on Vercel. |

The backend must list the app's origin in `APP_CORS_ALLOWED_ORIGINS`. Vercel's build settings and headers are in [`frontend/vercel.json`](frontend/vercel.json). Deploying on Vercel, the R2 CORS rule and the post-deploy smoke test: [docs/runbook.md](docs/runbook.md#frontend-on-vercel).

### JavaScript budget

The JavaScript a first load of `/login/` and of `/worker/` transfers must total at most 307,200 bytes **compressed** each (spec 5.1); `e2e/budget.spec.ts` enforces it. Last recorded (brotli): `/login/` 167,810 B and `/worker/` 178,029 B. They were 160,735 B and 169,202 B when the budget test was added.

### CI

Four jobs in `.github/workflows/ci.yml`: **Tests (H2, fast)** and **Tests (MySQL 8.4 + Flyway)** for the backend; **Frontend (lint, types, tests, build)** (`frontend`); and **Frontend end-to-end (Playwright)** (`frontend-e2e`), which runs after `frontend` against MySQL, moto and the backend jar.

---

## Sample calls

```bash
# Register (returns an access token, a refresh token and your customerId)
curl -X POST http://localhost:8081/api/v1/auth/register \
  -H "Content-Type: application/json" \
  -d '{"name":"Priya","email":"priya@example.com","password":"StrongPass123!"}'

# Search for an electrician in 110024
curl "http://localhost:8081/api/v1/workers/search?skillId=1&pincode=110024"

# Book a worker for two days (customerId must be your own)
curl -X POST http://localhost:8081/api/v1/bookings \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"customerId":1,"workerId":5,"skillId":1,"scheduledDate":"2027-02-01",
       "durationDays":2,"address":"B-12 Lajpat Nagar, New Delhi","notes":"Fix kitchen wiring"}'

# Cancel your own booking
curl -X PATCH "http://localhost:8081/api/v1/bookings/1/status?status=CANCELLED" \
  -H "Authorization: Bearer $TOKEN"
```

---

## Project structure

Modules (top-level packages); `ModularityTest` fails the build if one uses another's internals or if they depend on each other in a cycle:

```
src/main/java/com/handymanhub/
├── shared/         Errors, CORS, correlation IDs, health
├── identity/       Logins, roles, JWT and refresh tokens, security config
├── marketplace/    Workers, skills, contractors, customers, bookings, reviews
├── catalogue/      Trades and the tasks a mentor can assess
├── audit/          Append-only log of who did what
├── evidence/       Photos and notes of a worker's tasks
├── assessment/     Mentor assignments and assessments
├── scoring/        VCI competency scores, levels and their explanation
└── pilot/          Blinded practical tests and the pseudonymised research export
src/main/resources/db/migration/   Flyway V1–V30
.github/workflows/ci.yml           H2 + MySQL test jobs
docs/runbook.md                    Operating the pilot
docs/deploy-oracle.md              Deploying the backend on a cloud VM (Oracle Always Free or a VPS)
docs/deploy-home.md                Deploying it on a home computer with Tailscale Funnel
docs/deploy-aws.md                 Deploying it on one AWS EC2 server with S3
deploy/vm/                         Compose stack and scripts for both
frontend/                          HunarSetu pilot app (Next.js static export)
scripts/e2e-stack.sh               Backend stack for the frontend's end-to-end tests
```

---

## Deploying the pilot backend

The pilot backend runs from [`deploy/vm/`](deploy/vm/): MySQL 8.4, the backend and Caddy in Docker Compose, with nightly encrypted off-site backups. Two ways to host it:

- **A cloud VM** (Oracle Cloud Always Free, or any Ubuntu VPS): photos in Cloudflare R2, HTTPS from Let's Encrypt. Guide: [docs/deploy-oracle.md](docs/deploy-oracle.md).
- **AWS** (one small EC2 server, photos and backups in S3, about US$22 a month, covered at first by Free Tier credits). Guide: [docs/deploy-aws.md](docs/deploy-aws.md).
- **A home computer, no card needed:** photos stored locally in Garage, a public HTTPS address from Tailscale Funnel, backups to Google Drive through rclone. Guide: [docs/deploy-home.md](docs/deploy-home.md).

---

## Live demo

- API: https://handymanhub.onrender.com
- Docs: https://handymanhub.onrender.com/swagger-ui/index.html

The demo runs the `prod` profile: an **in-memory H2 database** that resets on every restart. Its schema comes from the same Flyway migrations as every other profile. It needs `JWT_SECRET` and `AUDIT_PSEUDONYM_KEY` (and optionally `ADMIN_EMAIL`/`ADMIN_PASSWORD`) set in the host's environment. It needs no object storage: uploaded photos are kept in memory and, like its data, vanish on restart.

---

### Moving an existing Railway database to Flyway

Older Railway deployments had their schema created by Hibernate (`ddl-auto: update`) and have no Flyway history table. Flyway refuses to start on such a database (`Found non-empty schema(s) ... but no schema history table`), which is intended: that schema is not the one the migrations describe. The data there is demo data, so drop and recreate the database before deploying; don't baseline it.

## Known limitations

These are known and deliberate gaps, not hidden ones:

- **A contractor's crew and its members are checked separately.** A contractor's own member workers can still be booked individually on a day their crew is booked.
- **A booking keeps a withdrawn worker linked to their kept records.** The customer knows who they hired; the booking row links that person, through the listing and profile, to the scores and ratings kept after withdrawal, for anyone with database access. A consent version that covers the marketplace must address it.
- **A withdrawn worker's photo evidence can still suggest its booking.** Withdrawal removes the link, but with database access the evidence row (task, trade, receipt time) and the bookings table can still point to the job. Accepted until a consent version covers the marketplace.
- **Login ↔ customer link is by email**, not a foreign key. Worker logins are linked by foreign key.
- **The rate limiter is in-memory**, so it is per instance. Running several instances needs a shared store (e.g. Redis + Bucket4j).
- **Access tokens last 15 minutes.** Consent withdrawal is effective immediately. A PIN reset revokes refresh tokens, but an access token already issued works until it expires.
- **The real R2 adapter is tested only when `MEDIA_S3_*` secrets are configured.** Without them CI checks its offline presigning, not real storage calls.
- **A skill level needs about four assessed items in practice.** A level shows at `n_eff ≥ 3`, and `n_eff` reaches 3 only when three items weigh exactly the same; three real items give slightly less.
- **Worker listings are public**, including pilot workers' names, until they withdraw. Phone numbers are returned only to an admin (a listing's phone is that worker's login id). A pincode is public if the listing has one.
- **Mentors cannot read a worker's competency** in Phase 1A: it would show them other raters' ratings.
- **Unassigned evidence is not reassigned.** It happens when a trade has no eligible mentor; see the runbook.
- **Reviews are customer ratings**, separate from the mentor assessments behind the skill card.

**The pilot app (frontend):**

- **A crash between the server rotating the refresh token and the phone saving it forces a new login.** Token refresh is single-flight within one tab, not across tabs.
- **Failed outbox items can only be deleted.** A permanent refusal cannot be fixed on the phone; the work is captured again.
- **Photos not yet saved are lost if Android kills the tab while the camera is open.**
- **A lost answer to a practical-test save can lead to a duplicate on resend:** that call has no idempotency key. The page says the test may or may not have been saved and reloads the list.
- **A session-ending 401 during a practical-test save goes to the login screen**, and the typed mark is lost.
- **Leaving the capture screen offline before the service worker has installed once shows the browser's offline page.** It installs on the first online visit.
- **The pilot worker list is saved on a mentor's phone** for offline assisted capture, and deleted at logout.
- **Unsent work stays on the phone after logout** until the same person logs in there again; another person never sends it.
- **A failed upload is visible only on the phone that holds it.** The server never received it, so no report shows it.
- **The Hindi strings need a native speaker's check**, and the consent text is still a draft awaiting ethics approval (owner work).

---

## Author

Shresth Bhargava | VIT Bhopal | Computer Science Engineering 2028

[LinkedIn](https://linkedin.com/in/shresth-bhargava) · [GitHub](https://github.com/shresthbhargava)
