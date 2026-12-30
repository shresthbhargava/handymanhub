# Day 3: practical-test lists, and workers manage their own bookings

**Revision 2.** This revision applies the Opus plan review and the owner's answers.

**Goal (Day 3):**
- **T1:** a versioned, in-app practical-test list for each trade. It must exist before the first practical test.
- **T2:** workers manage their own bookings, and contractor bookings are checked for overlaps (spec Phase 3, §4.7 and §8).

**Spec:** `docs/superpowers/specs/2026-12-24-hunarsetu-platform-design.md`, sections §2, §4.1, §4.7 and §8.

## Owner decisions (2026-12-30)

- **Scope.** Day 3 is T1 and T2 only.
  - Bookings becoming evidence (T3, below) moves to Day 4, with the employer basics after it if time allows.
  - Verified work in search (T4) is deferred until a consent version covers the marketplace. A public linked listing would expose the worker's name, phone number and pincode, and spec §7.2 limits use to skill assessment and the pilot.
- **Photos taken in a customer's home (T3):** the worker ticks a box saying the customer agreed. The app stores when it was ticked. The photo rules still apply.
- **Search (when T4 is built):** counts only, with the experimental label, opt-in, and closed on pilot.
- **Skill → trade mapping:** an admin links each marketplace skill to a trade.

## Controller rulings (from the plan review's owner questions)

- **Freezing a new list version.** Once tests exist under the current version, freezing version n+1 needs an explicit `confirm=true` and a reason, and is audited. This keeps a cohort from ending by accident.
- **Contractors.** A contractor is one crew, so overlapping contractor bookings are refused. This is the spec's "overlap fix".
- **Bookings becoming evidence is off on the pilot.** Pilot bookings could only be admin-created, and they would enter the research data. It gets a switch that defaults to true and is false on `pilot`, pinned in `PilotProfileConfigTest`. This is Day 4.

## Global constraints

- **Modules.**
  - `ModularityTest` must stay green.
  - New edges: marketplace → identity (exists), marketplace → catalogue (new, acyclic), and evidence → marketplace root API (Day 4).
  - Marketplace must never call scoring or evidence.
- **Migrations.**
  - V28 is T1. Later migrations are V29 and up.
  - Never edit an applied migration.
  - Bump `FlywayOnH2IntegrationTest`.
- **Switches.** New switches follow the open-default convention: true by default, false on `pilot`, and added to `PilotProfileConfigTest.SWITCHES` and the "Pilot switches" line.
- **Errors.** Every conflict is a 409 via `ConflictException`, never a 500.
- **Process.** Test first, run the full clean suite before each commit, check CI after every push, and have Opus review each task.

## Task T1: versioned practical-test lists per trade (do first)

**Schema (V28)**
- `practical_test_lists`:
  - `id`, `trade_id` (FK `trades`), `version`
  - `created_at`, `created_by` (FK `users`)
  - `frozen_at` (NULL), `frozen_by` (NULL, FK `users`)
  - `UNIQUE(trade_id, version)`
- `practical_test_list_tasks`:
  - `list_id` (FK), `task_id` (FK `tasks`)
  - `PK(list_id, task_id)`
- `practical_tests` gains a nullable `list_id` (FK). It stays nullable so that dev and demo databases with rows still migrate; the app enforces the rule.

**Rules**
- **Drafts.** A trade has at most one draft. A new draft gets `max(version)+1`. Creating a second draft is a 409. The unique key guards concurrent creates: catch `DataIntegrityViolationException` and turn it into a 409.
- **Locking.** Edit and freeze lock the draft row (`SELECT … FOR UPDATE`). Both refuse a frozen list with 409.
- **What freeze checks.** It refuses an empty list. Tasks must belong to the list's trade. It warns, as a response field and an audit detail, when a safety-critical task of the trade is missing.
- **What freeze records.** `frozen_at` and `frozen_by`, plus a `PRACTICAL_TEST_LIST_FROZEN` audit row with the trade code, version and task codes.
- **Current list.** The current list is the highest frozen `version`.

**Recording a test**
- `POST /api/v1/pilot/practical-tests` must carry `listId`.
- The server checks four things. Each failure is a 409 with a clear message such as "list changed, reload":
  - the list is frozen;
  - it belongs to the task's trade;
  - it is the trade's current list;
  - the task is on it.
- It also refuses `conductedAt < frozen_at`.
- A trade with no frozen list refuses recording.

**Security**
- `GET /api/v1/pilot/practical-test-lists/**` requires `hasAnyRole("ADMIN","ASSESSOR")`. Workers and mentors must not see the list, because it is meant to be independent of evidence.
- Admin create, edit and freeze sit under `/api/v1/admin/**`.
- Add both to the authorization test matrix.

**Export and analysis**
- `PracticalTestResult` gains `listVersion`, filled by `latestFor` from the tested row's own list.
- `competency.csv` gains `practical_test_list_version`.
- `analysis/`:
  - add the new column to `COMPETENCY_COLUMNS` in the same commit;
  - refuse a tested row whose version is blank;
  - when a trade has more than one version, refuse unless a version is chosen (`version=` argument);
  - add a dated README amendment (#19, 2026-12-30, before any pilot data) that replaces the hand-written list step with the in-app list;
  - keep one deviations-log line at the first test: the list id, version and SHA-256 of its task codes.
- Optional, only if cheap: a fourth export, `practical_test_lists.csv`. It is not required today.

**Frontend**
- An admin screen to make, edit and freeze a list. Freezing a new version while tests exist under the current one asks for confirmation and a reason.
- The assessor form offers only the current list's tasks and sends `listId`.
- hi and en text, with key parity.

**Tests**
- A second draft gets 409, including when two drafts are created concurrently.
- Freezing twice, or editing after freeze, gets 409.
- An empty freeze is refused.
- A task from another trade is refused.
- A missing safety-critical task produces the warning.
- An off-list task is refused, and so is a stale `listId`.
- Recording with no frozen list is refused, and so is `conductedAt` before `frozen_at`.
- Workers and mentors get 403 on the list endpoints.
- Recording under v1, then freezing v2: the export still says 1 for that row.
- The analysis refuses a blank version, and refuses mixed versions unless one is chosen.
- The confirm-and-reason rule for freezing.

## Task T2: workers manage their own bookings, and contractor overlaps

**Where it runs**
- On `pilot`, `/api/v1/bookings/**` is admin-only (Day 1). On a public server, customers can't book a linked listing (404).
- So every booking a worker can act on is admin-created until public listings exist. The e2e test uses an admin-created booking on a non-pilot profile. State this in the runbook.

**Worker actions**
- A worker's own listing is resolved by `ProfileDirectory.workerByUserId(...).workerListingId()`. That API already exists, so there is no new identity API.
- **New endpoints** (WORKER matcher):
  - `GET /api/v1/me/bookings` lists the worker's own bookings;
  - `POST /api/v1/me/bookings/{id}/status {next}` moves one of them.
- **Allowed transitions:**
  - accept: PENDING → CONFIRMED;
  - decline: PENDING → CANCELLED (declining applies to PENDING only);
  - start: CONFIRMED → IN_PROGRESS, not before `scheduledDate`;
  - complete: IN_PROGRESS → COMPLETED.
- **Forbidden:** any other booking, and any other transition. Customers and admins keep their existing rights.
- **Locking:** add `BookingRepository.findByIdForUpdate` (PESSIMISTIC_WRITE). Use it in `updateStatus`, `cancel` and the worker path, so a customer cancel and a worker start can't both win.
- **Completion time:** V29 adds `bookings.completed_at DATETIME(6) NULL`, set on → COMPLETED. Day 4 needs it for the 30-day window. Bookings already COMPLETED keep a null value.
- **Clean-up:** update the stale comment and message at `BookingService.java:177-184`, and remove the scaffolding comments in `WorkerBookingController`.

**Contractor overlaps**
- Add `ContractorRepository.findByIdForUpdate` and `findActiveContractorBookingsStartingBetween`. Use them in the existing READ_COMMITTED `create`, in the contractor branch.
- Creation only: PENDING bookings already block, because the query excludes only CANCELLED.
- Remove the README limitation.

**Frontend**
- A worker "My bookings" screen with accept, decline, start and complete, each with a confirm step.
- hi and en text, with key parity. Big tap targets. Offline: read-only, with the actions disabled.

**Tests**
- A worker can list and move only their own bookings. Another worker's booking gives 403 or 404, consistent with existing object-level authorization.
- A customer can't start or complete a booking.
- A start before `scheduledDate` is refused.
- Every invalid transition is refused.
- A concurrent customer cancel against a worker start: exactly one wins.
- A worker gets 403 on `/bookings/**` under the pilot profile.
- `completed_at` is set on completion.
- Contractor double-booking is refused, including a concurrent create.
- e2e: an admin creates a booking, and the worker accepts, starts and completes it in the UI.

## Day 4 (planned, not today): T3, a completed booking becomes evidence

The design is agreed and recorded here so Day 4 can start directly.

**Spec amendment, 2026-12-30.** This replaces §4.1/§4.7: there is no `BookingCompleted` event.
- A COMPLETED booking is offered to its worker for 30 days, measured by server time from `completed_at`.
- The worker attaches photos through `PUT /evidence/{uuid}` with `bookingId`, choosing a task in the booking skill's trade, and ticks the customer's photo permission.
- One booking has at most one evidence item.

**Design**
- **V30:**
  - `skills.trade_id` (nullable, FK), set by the admin through the existing `PATCH /api/v1/skills/**`;
  - a UNIQUE index and an FK on `evidence.booking_id`;
  - `evidence.customer_photo_permission_at`.
- **Booking lookup.** A root API, `marketplace.CompletedBookings`, returns `CompletedBooking(id, workerListingId, tradeId, completedAt, status)`. Evidence calls it.
- **Attachable list.** `GET /api/v1/me/bookings/attachable` (WORKER) lives in evidence. It lists the worker's own COMPLETED bookings from the last 30 days that have a mapped trade, a worker rather than a contractor, a non-null `completed_at` and no non-withdrawn evidence.
- **Checks on attach**, after `lockWorker`:
  - the booking is the worker's own;
  - the task is in the mapped trade;
  - the worker has active consent;
  - permission is true;
  - `existsByBookingIdAndStatusNot(WITHDRAWN)` finds nothing, otherwise 409;
  - the capture is SELF, not ASSISTED.
- **Replays.** `repeatOf` includes `bookingId` and the permission. A true replay succeeds even after the booking's window has passed.
- **Audit.** `EVIDENCE_CREATED` details include `bookingId` and the permission.
- **Outbox.** `OutboxItem` and `EnqueueInput` gain the two optional fields. New `FailureCode`s with their own wording: "job too old to attach" and "photos already added for this job".
- **Withdrawal.** It clears `evidence.booking_id`. `booking_id` never appears in `EvidenceDto`, mentor views or exports.
- **Pilot.** The switch is false on pilot.
- **Pilot clean-up.** Add a pilot-profile Flyway test proving that `afterMigrate.sql` still runs with the new FK in place.

## Deferred: T4, verified work in search

Waits for a consent version that covers the marketplace. When it is built:
- **Ownership.** Scoring implements a marketplace-defined interface (scoring → marketplace), never marketplace → scoring.
- **Counts.** Use one shared filter with the passport (`items > 0 && !safetyCapped`).
- **Opt-in.** Under `lockWorker`, with an allow-list of consent versions. Withdrawal resets it.
- **Cost.** Load the bias model once per page.

## Review focus

1. A practical test can be recorded only against the trade's current frozen list. Version and list id come from the row, and the export and analysis carry them.
2. List reads are ADMIN/ASSESSOR only.
3. A worker can act only on their own bookings, and only through the allowed transitions. The booking row lock makes concurrent customer and worker actions safe.
4. Contractor overlap holds under concurrency, and no new lock order can deadlock.
5. No pilot participant becomes visible. Every new switch follows the open-default convention and is pinned.
