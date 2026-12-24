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

It also holds the backend of the **HunarSetu pilot** (Phase 1A): workers photograph their tasks, mentors assess them, and each worker gets a skill score that explains itself. Workers consent before anything is recorded and can withdraw. Operating it: [docs/runbook.md](docs/runbook.md).

---

## Tech stack

| Layer | Technology |
|---|---|
| Language | Java 17 |
| Framework | Spring Boot 3.3.6 |
| Security | Spring Security, JWT (JJWT 0.12.7), BCrypt |
| Database | MySQL 8 (Flyway migrations, 24 so far) |
| ORM | Spring Data JPA / Hibernate |
| Testing | JUnit 5, Mockito, MockMvc, H2 + real MySQL in CI |
| CI | GitHub Actions (H2 job + MySQL 8.4 job) |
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
| `MEDIA_STORE` (`media.store`) | Optional | `memory` (default; photos are lost on restart) or `s3`. The `railway` profile sets `s3`; the `prod` demo keeps `memory`. |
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
| Booking status | Admin moves the lifecycle; a customer may only cancel their own |
| Worker booking history | `ADMIN` (contains customer addresses) |
| Review | Only the customer who made the (completed) booking |

A customer login is linked to its customer profile by email. That rule is in one place (`security/Ownership.java`) so it can be replaced by a foreign key later.

**Abuse protection**
- Login, PIN login, register and refresh are rate limited per client IP (default 5 requests per 15 minutes).
- The client IP comes from the connection. Behind a proxy, Tomcat's `RemoteIpValve` (`server.forward-headers-strategy: native`) resolves it and trusts only private-range proxy hops, so a spoofed `X-Forwarded-For` cannot bypass the limit.
- Expired or tampered tokens are treated as anonymous: public endpoints keep working, protected ones return a JSON 401.

---

## Preventing double bookings

A worker can never hold two overlapping bookings, even when requests arrive at the same moment.

1. `create()` locks the worker row (`SELECT … FOR UPDATE`). Requests for the same worker queue up; requests for different workers don't block each other.
2. The method runs at `READ COMMITTED`, so after waiting on the lock the overlap check sees the booking the previous request just committed. With the lock alone, MySQL's default `REPEATABLE READ` reads an older snapshot: in testing, 8 concurrent requests still produced 8 bookings.
3. It compares date ranges, not just start dates. Bookings overlap when `start1 ≤ end2` and `end1 ≥ start2`, so a 3-day job on the 10th blocks the 11th.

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
| POST | `/api/v1/reviews` | Booking's customer |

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
| POST | `/api/v1/pilot/practical-tests` | Assessor |
| GET | `/api/v1/pilot/practical-tests?workerProfileId=` | Admin or assessor |
| GET | `/api/v1/pilot/export/competency.csv` · `/pilot/export/ratings.csv` | Admin; pseudonymised |
| POST | `/api/v1/admin/workers/{workerProfileId}/consent-withdrawal` | Admin; irreversible |

- **Rubrics:** `GET /trades/{code}/tasks` returns each task's `rubricJson`. A `PUT /admin/tasks/{taskId}` without `rubricJson` keeps the stored rubric; `"[]"` clears it.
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

369 tests (unit and integration) run against in-memory H2; the 2 that talk to real object storage are skipped unless the `MEDIA_S3_*` variables are set. CI runs the same suite again on MySQL 8.4 with the real Flyway schema. To do that locally against a MySQL on port 3306:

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
src/main/resources/db/migration/   Flyway V1–V24
.github/workflows/ci.yml           H2 + MySQL test jobs
docs/runbook.md                    Operating the pilot
frontend/                          Git submodule (Next.js client)
```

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

- **Login ↔ customer link is by email**, not a foreign key. Worker logins are linked by foreign key.
- **Contractor bookings are not checked for overlaps**; only individual workers are.
- **The rate limiter is in-memory**, so it is per instance. Running several instances needs a shared store (e.g. Redis + Bucket4j).
- **Access tokens last 15 minutes.** Consent withdrawal is effective immediately. A PIN reset revokes refresh tokens, but an access token already issued works until it expires.
- **The real R2 adapter is tested only when `MEDIA_S3_*` secrets are configured.** Without them CI checks its offline presigning, not real storage calls.
- **A skill level needs about four assessed items in practice.** A level shows at `n_eff ≥ 3`, and `n_eff` reaches 3 only when three items weigh exactly the same; three real items give slightly less.
- **Worker listings are public**, including pilot workers' names, until they withdraw. Phone numbers are returned only to an admin (a listing's phone is that worker's login id). A pincode is public if the listing has one.
- **Mentors cannot read a worker's competency** in Phase 1A: it would show them other raters' ratings.
- **Unassigned evidence is not reassigned.** It happens when a trade has no eligible mentor; see the runbook.
- **Workers can't act on bookings** through the API; an admin moves them through the lifecycle.
- **Reviews are customer ratings**, separate from the mentor assessments behind the skill card.

---

## Author

Shresth Bhargava | VIT Bhopal | Computer Science Engineering 2028

[LinkedIn](https://linkedin.com/in/shresth-bhargava) · [GitHub](https://github.com/shresthbhargava)
