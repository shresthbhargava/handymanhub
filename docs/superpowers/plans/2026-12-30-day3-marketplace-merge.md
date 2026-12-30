# Day 3: practical-test lists, and the marketplace merge (Phase 3)

**Status:** draft. Before any code is written, an Opus plan review checks it.

**Goal.**
- **The pilot needs:** a versioned, in-app list of practical-test tasks for each trade. The owner decided this on 2026-12-29, and it must exist before the first practical test.
- **Spec Phase 3 (§4.7, §8):**
  - a worker can manage their own bookings;
  - a completed booking becomes assessable evidence;
  - search shows verified work next to customer stars;
  - contractor bookings are checked for overlaps (README limitation).

**Spec:** `docs/superpowers/specs/2026-12-24-hunarsetu-platform-design.md`, sections §2 (roles), §4.7, §5 (search) and §8 (Phase 3 row).

## Findings that shape the plan

- **Marketplace skills are not linked to catalogue trades.** `skills` (Electrician, Plumber…, seeded by V7) and catalogue `trades`/`tasks` are separate tables. Evidence needs a catalogue `task_id` (NOT NULL), so a booking can become evidence only if its skill maps to a trade.
- **Linked listings are private (Day 1 Part A).** A listing linked to a worker profile is invisible to everyone except admins, everywhere. On the pilot server the whole marketplace is admin-only.
  - "Search shows verified work" therefore needs the worker to opt in to a public listing.
  - That is outside consent v1, the same problem as the passport.
- **Booking photos are taken in a customer's home.** The customer never agreed to that. Spec §4.7 says the customer is not asked to rate the skill, but it says nothing about photo permission.
- **`evidence.booking_id` already exists** (V21, nullable). No code uses it yet.

## Owner decisions (confirmed by the owner, 2026-12-30: "Agree with defaults")

1. **Search shows counts only, not levels.** This is the same rule the owner set for the passport: "N assessed pieces of work, M mentors", with the experimental label, shown next to customer stars. The spec's "verified level + strength" waits until Phase 2 validates the score.
2. **Customer permission for photos.** Before attaching photos to a booking, the worker ticks "The customer agreed to photos of this job". The photo rules (EXIF stripping, no faces guidance) apply as they do today. The customer is never asked to rate skill.
3. **Public listing for a linked worker is opt-in.** It is off by default, gated by `app.marketplace.linked-listings-public`, and that setting is false on `pilot`. It needs a consent version that covers the marketplace, as passports do.

## Global constraints (as on Days 1–2)

- **Modules.** `ModularityTest` must stay green.
  - marketplace may use identity, catalogue and shared root APIs.
  - evidence may use marketplace only through a new root API, or through an event; evidence must not import marketplace internals.
  - Check the direction of every new edge: no cycles.
- **Migrations.** `V28` and later. Never edit an applied migration. Bump `FlywayOnH2IntegrationTest`.
- **Pilot profile stays closed.** `PilotProfileConfigTest` pins every new switch.
- **Process.** Test first; the full clean suite before each commit; check CI after every push; Opus review per task.

## Task T1: versioned practical-test lists per trade (pilot-critical; do first)

- **V28 creates two tables.**
  - `practical_test_lists`, with columns `id, trade_id, version, created_at, created_by, frozen_at`. A list is unique per (trade, version).
  - `practical_test_list_tasks`, with columns `list_id, task_id`.
- **Admin endpoints.**
  - Create a draft list for a trade: the next version number, chosen tasks that must belong to that trade.
  - Edit the draft.
  - **Freeze** it. A frozen list can never change again. At most one frozen list per trade is "current": the latest frozen one.
- **Assessor.** `POST /api/v1/pilot/practical-tests` accepts only tasks on the trade's current frozen list. Any other task gets 409 with a clear message. If the trade has no frozen list, the endpoint refuses. The assessor screen offers only those tasks.
- **Storage and export.** The `practical_tests` row records `list_id` (new nullable column). The export adds a `practical_test_list_version` column to `competency.csv`. Also update:
  - `analysis/` (`COMPETENCY_COLUMNS`, `test_exports.py`);
  - the README: "results are pooled only within one list version", plus a refusal if the file has more than one version per trade;
  - the runbook steps, which replace the hand-written deviations-log step.
- **Frontend.** An admin screen to make, edit and freeze a list, plus the assessor form change. hi and en text.
- **Tests.**
  - A frozen list can't change.
  - A task from another trade can't be added.
  - An off-list task is refused.
  - With no frozen list, recording is refused.
  - The version number goes up.
  - The export column is filled.
  - The analysis refuses mixed versions.

## Task T2: workers manage their own bookings, and contractor overlaps

- **Worker status changes.** A WORKER whose linked listing is the booking's worker may move it CONFIRMED → IN_PROGRESS → COMPLETED. They may also accept (PENDING → CONFIRMED) or decline (→ CANCELLED). They may not change anyone else's booking.
  - This reuses the existing transition table (`BookingService` around line 278) and object-level authorization.
  - It needs a root API from identity: the worker's own listing id (`ProfileDirectory`).
- **Contractor overlaps.** Creating or confirming a contractor booking is checked for overlap, the same way worker bookings are: the same `SELECT … FOR UPDATE` pattern and the same tests.
- **Tests.**
  - A worker moves their own booking.
  - A worker can't move another worker's booking.
  - A customer can't complete a booking.
  - Contractor double-booking is refused, including a concurrent attempt.
- **Docs.** Remove the README limitation.

## Task T3: a completed booking becomes evidence

- **Skill → trade mapping.** V29 adds a nullable `trade_id` to `skills`, which the admin sets on the catalogue screen. A booking whose skill has no mapped trade can't be attached.
- **No automatic draft.** Evidence needs a task, and only the worker knows which task the job was. So a completed booking is not turned into a draft by itself. Instead:
  - **Prompt.** `GET /api/v1/me/bookings/attachable` lists the worker's own COMPLETED bookings from the last 30 days that have a mapped trade and no submitted evidence yet.
  - **Attach.** The evidence capture flow (`PUT /evidence/{uuid}`) accepts an optional `bookingId` and `customerAgreedToPhotos: true`. The server checks:
    - the booking is the worker's own, COMPLETED, within 30 days, with a mapped trade;
    - the chosen task belongs to that trade;
    - the worker has active consent;
    - `customerAgreedToPhotos` is true (otherwise 400);
    - one booking links to at most one evidence item.
  - **Afterwards.** Assessment, scoring and withdrawal work exactly as for any other evidence.
  - **Why this replaces the event the spec names (§4.1).** It removes a draft that has no task, and a cross-module write.
- **Frontend.** On worker home: "Add photos from a finished job". The worker picks a booking, then a task in its trade, ticks the customer-permission box, and continues with the normal capture flow (outbox and offline work unchanged). hi and en text.
- **Tests.**
  - attachable list rules;
  - every server check above;
  - the evidence row carries `booking_id`;
  - withdrawal still removes it;
  - the export is unchanged;
  - e2e: booking completed → photos attached → mentor assesses.

## Task T4: verified work in search (opt-in, counts only)

- **Flag.** `app.marketplace.linked-listings-public`: default false, false on `pilot`, pinned.
- **Worker opt-in.** It is only possible when the flag is true. `POST /api/v1/me/listing/visibility {public: bool}` stores `listing_public` on the worker profile (V30) and is audited.
- **Visibility.** `ListingVisibility` treats a linked listing as public only if both the flag and the worker's opt-in are true. Withdrawal turns it off.
- **Search.** Search and profile responses add `verified: {items, mentors}` per trade, from `Competency.evidenceCounts`, which also hides safety-capped trades. It is shown only for public linked listings, with the experimental label, next to customer stars.
- **Tests.**
  - With the flag off, linked listings stay hidden (Day 1 tests still pass).
  - Opt-in works only when the flag is on.
  - Withdrawal resets it.
  - Counts match the passport counts.
  - The pilot profile keeps everything closed.

## Order

T1, then T2, then T3, then T4. T1 gates the pilot; T4 is the first to cut if time runs short.

## Review focus

1. **Practical tests come only from the frozen current list.** No path records a test off the list, and the export and analysis carry the version.
2. **No pilot participant becomes visible to the public.** Check T4's flag, the opt-in, withdrawal, and `PilotProfileConfigTest`.
3. **Booking evidence needs** the worker's own completed booking, matching trade and task, active consent and the customer's photo permission. Evidence can never be attached to someone else's booking.
4. **Worker status changes** can't touch other people's bookings, and the contractor overlap check holds under concurrency.
5. **Module edges stay acyclic.** Evidence must not reach into marketplace internals.
