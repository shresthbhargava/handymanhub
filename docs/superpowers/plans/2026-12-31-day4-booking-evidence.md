# Day 4: a completed booking becomes evidence (T3)

**Status:** Design agreed. It was produced and checked by the Day 3 Opus plan review, and recorded in `2026-12-30-day3-marketplace-merge.md` under "Day 4". This file turns that design into the build brief. There is no separate plan review, by a controller ruling: the design has already been reviewed.

**Goal:** When a worker finishes a booking, they can add photos of that job as evidence (spec Phase 3, §4.7). Mentors then assess it like any other evidence.

**Spec:** `docs/superpowers/specs/2026-12-24-hunarsetu-platform-design.md`, sections §4.1, §4.7 and §8.

## Owner decisions
- **Customer photo permission:** the worker ticks a box to confirm the customer agreed to the photos. The time of the tick is stored. The photo rules (EXIF stripped, no faces guidance) still apply.
- **Skill and trade:** an admin links each marketplace skill to a trade.
- **Pilot:** booking-to-evidence is off on the pilot server.

## Spec amendment (2026-12-30): there is no `BookingCompleted` event
- A COMPLETED booking is offered to its worker for 30 days, by server time from `completed_at`.
- The worker attaches photos through `PUT /evidence/{uuid}` with `bookingId`. They choose a task in the booking skill's trade and tick the customer's permission.
- One booking has at most one evidence item.

Record this amendment in the spec file, in §4.7.

## Global constraints
- **Modules.**
  - `ModularityTest` stays green.
  - New edges: evidence → marketplace root API (`marketplace.CompletedBookings`), and marketplace → catalogue (for `skills.trade_id`).
  - Marketplace never calls evidence or scoring.
  - The attachable list lives in **evidence**.
- **Migrations.** Use **V31** only. Never edit an applied migration. Bump `FlywayOnH2IntegrationTest` to 31.
- **Pilot switch.**
  - Add `app.booking-evidence.enabled`: true by default, false in `application-pilot.yml`.
  - Add it to `PilotProfileConfigTest.SWITCHES` and to the "Pilot switches" startup line.
  - When it is off, the attachable list answers 404, and any `bookingId` on capture is refused with 404.
- **Errors.** Every conflict is a 409, never a 500. In particular, the unique index must never surface as a 500, because the outbox would then retry it forever.
- **Process.** Test first, full clean suite before each commit, check CI after every push.

## Task T3

**V31**
- `skills.trade_id`, nullable, FK to `trades`.
- `evidence.booking_id`: add a UNIQUE index and an FK to `bookings`.
- `evidence.customer_photo_permission_at DATETIME(6) NULL`.

**Skill → trade.** The admin sets `tradeId` through the existing ADMIN `PATCH /api/v1/skills/**`. The admin catalogue or skills screen gets a trade picker (hi/en).

**Booking lookup.** A root API, `marketplace.CompletedBookings`, has two methods:
- `forWorker(workerListingId, since)` returns the attachable candidates.
- `byId(id)` returns `Optional<CompletedBooking>`.

`CompletedBooking(id, workerListingId, tradeId, completedAt, status)` has a null `tradeId` when the skill is unmapped. Contractor bookings (no worker) never appear.

**Attachable list.** `GET /api/v1/me/bookings/attachable` (WORKER, add the matcher) lives in evidence. It lists the worker's own bookings that meet all of these:
- COMPLETED, with a non-null `completed_at` in the last 30 days;
- a mapped trade;
- no SUBMITTED evidence (a booking held by a draft is still offered; attaching supersedes the draft).

Each item carries the id, skill name, scheduled date, trade and that trade's tasks.

**Attaching.** `PUT /evidence/{uuid}` gains two optional fields, `bookingId` and `customerAgreedToPhotos`.

These checks run in order, after `consents.lockWorker`. The status code for each failure is given.

| Check | On failure |
|---|---|
| The switch is on | 404 |
| The capture is SELF (ASSISTED with a `bookingId`) | 400 |
| The booking exists and is the caller's own listing | 404 / 403, consistent with `/me/bookings` |
| It is COMPLETED, `completed_at` not null, within 30 days of server time | 409 `bookingTooOld` |
| The skill is mapped to a trade | 409 `bookingNotAttachable` |
| The task is in that trade | 400 |
| `customerAgreedToPhotos == true` | 400 |
| `existsByBookingIdAndStatusNot(WITHDRAWN)` finds nothing, once the worker's own DRAFT of this booking is superseded | 409 `bookingAlreadyHasEvidence` |

- If the check passes, store `booking_id` and `customer_photo_permission_at = now`.
- `repeatOf` includes `bookingId` and the permission. A true replay succeeds even after the booking's window has passed. A replay with a different `bookingId` is a 409.
- The `EVIDENCE_CREATED` audit details include only `fromBooking: true` (controller ruling, fix round 1: no `bookingId` or `customerPhotoPermission` in the audit log, which outlives a withdrawal).
- **Supersede** (controller ruling, fix round 1): under the worker's lock and before the booking checks, another DRAFT of the same worker holding the booking is withdrawn, its photos deleted, and audited as `EVIDENCE_SUPERSEDED` `{fromBooking: true}`. A SUBMITTED holder is a 409.

**Withdrawal.** `Evidence.withdraw()` clears `booking_id` and `customer_photo_permission_at`. `booking_id` never appears in `EvidenceDto`, mentor views or exports. Add a test.

**Frontend**
- On worker home: "Add photos from a finished job", shown only when `NEXT_PUBLIC_BOOKINGS_ENABLED=true`.
- The flow: the worker picks a booking from the attachable list, then a task in its trade, then ticks "The customer agreed to photos of this job". Then the normal capture flow runs.
- The outbox: `OutboxItem` and `EnqueueInput` gain the two optional fields. Old queued items stay valid. New `FailureCode`s with their own words, so a permanent 4xx marks the item FAILED and keeps the photos:
  - "This job is too old to add photos to"
  - "Photos were already added for this job"
- hi and en with key parity. Big tap targets.

**Pilot clean-up.** Add a pilot-profile Flyway test showing that `afterMigrate.sql` still runs with the new FK on `evidence.booking_id`.

**Day 3 leftover.** Add a reverse-order withdrawal test:
1. Hold the listing lock in a transaction.
2. Start the withdrawal and assert it waits.
3. Insert a PENDING booking and commit.
4. Assert the withdrawal cancels it.

**Tests**
- **The attachable rules:** each exclusion (old, unmapped, contractor, null `completed_at`, has evidence, another worker's) has its own test.
- **Attach checks:** every check in the table above, with its status code.
- **Duplicates:**
  - a second UUID for the same booking gets 409 while the first is SUBMITTED (a DRAFT is superseded);
  - a replay with a different `bookingId` gets 409;
  - a true replay after the window passes still gets 200.
- **Concurrency:** two attaches to the same booking at the same moment: both get 201, exactly one non-withdrawn row holds the booking, never a 500.
- **Lifecycle:** withdrawal clears `booking_id`, and the export and mentor views never contain it.
- **Pilot:** with the switch off, everything answers 404.
- **Modules:** `ModularityTest` passes with the new edges.
- **e2e:** an admin maps the skill and creates a booking; the worker accepts, starts and completes it; the worker attaches photos with permission; a mentor sees the item in the queue.

## Review focus
1. Evidence can be attached only to the worker's own completed, mapped, in-window booking, with permission, and at most once, including under concurrency and outbox replays.
2. `booking_id` never leaks into mentor views, exports or DTOs, and withdrawal clears it.
3. No 500 can reach the outbox (unique index, FK).
4. The pilot switch closes it all, and is pinned.
5. The module edges stay acyclic.
