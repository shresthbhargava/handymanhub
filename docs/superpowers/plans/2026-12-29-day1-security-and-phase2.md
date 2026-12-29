# Day 1: pre-pilot security fixes and Phase 2 code

**Revision 2.** This version applies the Opus plan review: all 14 required changes and most of the suggestions.

**Goal:** Close three privacy and security gaps before any real participant is onboarded. Then build Phase 2's code: the weekly operations report, mentor bias correction, the collusion report and the analysis notebook.

**Spec:** `docs/superpowers/specs/2026-12-24-hunarsetu-platform-design.md`. The relevant sections are §4.5 (VCI v2), §4.6 (bias correction), §6 (Observability, the weekly admin report) and §8 (the Phase 2 row).

**Stack:** Spring Boot 3.3.6, Java 17, Spring Modulith, MySQL 8.4 and H2, Flyway. The frontend is a Next.js static export. The analysis uses Python 3 with pandas, numpy and scipy.

## Global constraints

- **Small commits.** Each task ends green and is committed on its own.
- **Tests first.** Write the failing test first and watch it fail.
- **Module boundaries.** `ModularityTest` must pass. Modules talk only through root-package API types; never import another module's `model`, `service` or `repository`.
  - marketplace already depends on identity's API (`User`, `UserDirectory`, `ProfileDirectory`, …), so that is allowed. identity must not depend on marketplace.
  - scoring reads assessments only through `AssessmentQueries` and evidence only through `EvidenceQueries`.
  - `pilot` may depend on `scoring`. `scoring` must not depend on `pilot`.
- **Migrations.** New tables go in `V25__…` and later. Never edit an applied migration. Every migration must work on H2 (MODE=MySQL) and on MySQL 8.4. Update `FlywayOnH2IntegrationTest`, which asserts the latest version, in the same commit.
- **Experimental label.** Every score display keeps it.
- **Reproducibility.** Scores stay a pure function of stored rows, including the stored bias model. The explanation names the model method and the model run.
- **Dependencies.** No new backend or frontend runtime dependencies.

**Order:** A3, A2, A1 (all three before onboarding), then B3, B1 (backend), B2 (backend), B4. Frontend extras come last and can move to Day 2 if time runs out.

---

## Part A: security, before the pilot

### Task A3: the pilot database never holds demo data

**Problem.**
- V7, V9 and V10 seed 4 contractors, 7 workers with phone numbers, 5 customers, 6 bookings and worker skills.
- `marketplace/config/DataInitializer.java` also re-seeds a "Demo Customer" and 3 demo workers on every start where `customers` and `workers` are empty. It has no profile or property guard.
- Phones must be unique, so a real worker who shares a demo phone number can't be onboarded.

**Fix.**
1. **DataInitializer guard.** Give `DataInitializer` the condition `@ConditionalOnProperty(name = "app.seed.demo-data", havingValue = "true", matchIfMissing = true)`, and set `app.seed.demo-data: false` in `application-vm.yml`.
2. **Flyway callback.** Add `src/main/resources/db/pilot/afterMigrate.sql`. This is a Flyway SQL callback, not a migration: it runs after every migrate, writes no history row, carries no checksum, and can't break validation if an older image or the default profile ever runs.
   - `application-vm.yml` sets `spring.flyway.locations: classpath:db/migration,classpath:db/pilot`.
   - The script uses only single-table `DELETE … WHERE … AND NOT EXISTS (SELECT 1 FROM <other table> …)`. It never uses a multi-table `DELETE … JOIN` (H2 rejects it) and never a subquery on the table being deleted from (MySQL error 1093).
3. **Deletion order.** Every match must hit both name and phone of a V7 row, using the literal V7 values.
   1. `reviews`, then `bookings`, whose `customer_id` is a matched seed customer.
   2. `worker_skills` of seed workers that are not linked to a `worker_profiles` row.
   3. Seed workers that are unlinked and that no remaining `bookings` or `reviews` row references.
   4. Seed customers that no remaining `bookings` or `reviews` row references.
   5. Seed contractors that no remaining `workers`, `bookings` or `reviews` row references.

   `skills` is never touched.
4. **Tests.**
   - `PilotSeedCleanupTest` (H2): migrate a fresh database with both locations. Assert the seed workers, customers, contractors, bookings and worker_skills are gone, the 10 skills and a non-seed worker remain, and a second migrate is a no-op. Also link one seed worker to a worker profile before the clean-up and assert it survives, along with its contractor.
   - **Context test:** start the app with `app.seed.demo-data=false` on an empty schema and assert 0 customers and 0 workers.
   - **MySQL check:** `test-mysql` CI runs the `afterMigrate.sql` statements inside a transaction that is rolled back, against the shared `hh_test` database. That proves MySQL accepts them.
   - **`VmProfileConfigTest`** (in the style of `DeployedProfilesUseFlywayTest`): `application-vm.yml` has both Flyway locations, `app.registration.enabled: false`, `app.seed.demo-data: false` and `app.marketplace.public: false`.

### Task A2: self-registration can be switched off, and is off on the pilot server

- **Property.** Add `app.registration.enabled`, default `true`. `application-vm.yml` sets it to `false`.
- **When closed,** `POST /api/v1/auth/register` throws `AccessDeniedException("Registration is closed")`. The handler returns 403 with that message, and nothing is created.
- **Tests:** `registrationClosedReturns403AndCreatesNoUser`, `registrationOpenByDefault`. Nothing in the frontend or e2e calls register.

### Task A1: pilot participants' listings never show to the public

**Already done.** Phones are already hidden from non-admins (`WorkerController.callerIsAdmin`, tested by `WorkerListingPrivacyIntegrationTest.onlyAnAdminSeesAListingsPhone`). Leave that as it is.

**Gaps:**
- Listings linked to a pilot worker profile still appear to non-admins in lists and by id.
- `/workers/{id}/skills`, `/workers/{id}/rating` and `/reviews/worker/{id}` answer 200 for them, but 404 for unknown ids, so they reveal which ids exist.
- A customer can book a pilot listing by guessing its id. The response then carries the worker's name, and the error messages reveal that the listing exists.
- During onboarding, a listing is created by `POST /workers` before it is linked. A listing still pending link (after a reload or a failed link) is invisible to the "linked" check.

**Fix:**
1. **Pilot server: the marketplace is admin-only.** Add `app.marketplace.public`, default `true`, and set it to `false` in `application-vm.yml`.
   - When it is false, every `GET /api/v1/workers/**`, `/reviews/**`, `/contractors/verified` and `/skills/**` route requires ADMIN. The pilot has no marketplace and the pilot frontend reads these routes only as admin.
   - This also covers listings still pending link.
   - It is implemented in `SecurityConfig`, read from the property.
2. **Everywhere, including the marketplace:** a listing linked to a worker profile is a *private* listing.
   - **The rule.** For non-admin callers, a private listing answers exactly like an unknown id. That holds on every by-id endpoint (`/workers/{id}`, `/workers/{id}/skills`, `/workers/{id}/rating`, `/reviews/worker/{id}`) and on the booking path, and private listings are excluded from the list endpoints.
   - **Implementation.**
     - One `publicListing(id)` check sits in the marketplace services.
     - Linked ids come from identity's `ProfileDirectory` (an API type marketplace may use). Add a `linkedListingIds()` method returning a `Set<Long>`.
     - List queries stay in JPQL with `AND (:noLinked = true OR w.id NOT IN :linked)`. The empty set is guarded so the `IN ()` clause stays valid.
     - **No native SQL:** Spring Data passes sort properties into native SQL as written, so `?sort=dailyRate` would break.
3. **Tests.** Extend `WorkerListingPrivacyIntegrationTest` with:
   - `aPilotListingIsHiddenFromNonAdminsInListsAndById`
   - `aPilotListingAnswersLikeAnUnknownIdOnSkillsRatingAndReviews`
   - `aCustomerCannotBookAPilotListing` (same response as for an unknown id)
   - `adminStillSeesPilotListings`
   - `sortByDailyRateStillWorksForAnonymousCallers`
   - `withMarketplaceClosedAnonymousWorkerListIs401` (uses `app.marketplace.public=false`)

---

## Part B: Phase 2 code

### Task B3: the weekly operations report (§6). It lives in `pilot`.

**New root-package API methods** (each tested in its own module):
- `AssessmentQueries.openAssignments()`: open count and overdue count.
- `AssessmentQueries.assessmentsBetween(from, to)`: each assessment's mentor, `assigned_at`, `assessed_at`, and whether it supersedes an earlier one.
- `EvidenceQueries.submittedBetween(from, to)`: a count.
- `EvidenceQueries.staleDrafts(olderThan)`: rows with `status = 'DRAFT' AND server_received_at < olderThan`.
- `ConsentRegistry.withdrawalsBetween(from, to)`
- `PracticalTests.recordedBetween(from, to)`
- `BiasModels.current()`: once B1 exists. Until then the report shows "none".
- Names come from `UserDirectory.byIds`.

**Endpoint:** `GET /api/v1/admin/ops-report?days=7`, ADMIN only.
- **Range:** `days` must be 1–90. Anything else throws `IllegalArgumentException`, which maps to 400. Don't use `@Min`/`@Max`: those would surface as 500.
- **Contents:**
  - evidence submitted in the window;
  - assessments recorded;
  - current open and overdue assignments;
  - single-rater items;
  - drafts more than 24 h old;
  - practical tests recorded;
  - consent withdrawals;
  - the bias model;
  - **turnaround per mentor and overall:** hours from an assignment's `assigned_at` to its first assessment, excluding superseding ones.
- **Median:** computed in Java, because MySQL has no `MEDIAN`. An even count takes the mean of the two middle values. No values gives `null`, not 0.

**Tests:**
- `opsReportCountsTheWindow`
- `medianTurnaroundPerMentorEvenAndOdd`
- `noAssessmentsGivesNullMedian`
- `staleDraftsAreCounted`
- `daysOutOfRangeIs400`
- `nonAdminIs403`

**Frontend and CSV (Day 2 if time runs short):** an `/admin/report/` page with a days selector of 7, 14 or 30, hi/en text with key parity, and `GET /api/v1/admin/ops-report.csv`.

### Task B1: mentor bias correction (§4.6). It lives in `scoring`.

**Model (spec §4.6):**
- **Input:** `assessments.ratingsFor(evidence.submittedEvidenceIds())`, the same filtered view scoring already uses: live assessments only, cancelled raters excluded, withdrawn evidence excluded.
- **Co-rated item:** an item with 2 or more non-null ratings. Ratings exist only on APPROVED decisions, so an item with one APPROVED rater and one NEEDS_MORE rater is not co-rated.
- **Leniency:** for each mentor *m*, `leniency_m = mean over m's co-rated items of (r_m − mean of the other raters' ratings)`. `n_m` is the count of those items.
- **Shrinkage:** `shrunk_m = leniency_m × n_m / (n_m + 5)`.
- **Corrected rating:** `clamp(r − shrunk_m, 1, 5)`. A mentor not in the model counts as 0. The method is named `dev-shrink-1`.

**Storage:** `V25__create_bias_model.sql` creates two tables.
- `bias_model_runs (id, model_version, computed_at, items_used)` has one row per run, including runs that produce no mentors.
- `mentor_leniency (id, run_id FK, mentor_profile_id, leniency DECIMAL(6,4), co_rated_items, shrunk DECIMAL(6,4))`.
- The current model is the latest run. A run is written in one transaction.
- Scores always read the stored DECIMAL values, never in-memory doubles, so a score computed right after a recompute and one computed later agree.

**Code:**
- **Model and computation:** `BiasModel` (a value type with `EMPTY`) and a pure, unit-tested `BiasCorrection.compute(List<EvidenceRatings>)`.
- **Service:** `BiasModelService` handles recompute and current, and loads the model once per `forWorker` call or export, never per task.
- **Scheduling:** `@EnableScheduling`, behind `app.scheduling.enabled` (default `true`, `false` in test config). The job runs as `@Scheduled(cron = "0 0 1 * * *", zone = "Asia/Kolkata")`. Every run is audited with `AuditActor.system()`.
- **Admin endpoints:** `POST /api/v1/admin/bias-model/recompute` and `GET /api/v1/admin/bias-model` (rows plus run id, version and `computedAt`).

**Scoring changes:**
- `VciCalculator.scoreTask` gains a `BiasModel` parameter. The 3-argument form stays and delegates with `BiasModel.EMPTY`.
- `term()` becomes `mapToDouble(r -> clamp(r - shrunk(mentor)))`. `counts()` is unchanged, since it looks at decisions only.
- `EvidenceTerm.rawRating` is filled for ADMIN views only. On a single-rater item the gap would reveal the mentor's leniency to the worker.
- `SkillCardDto` gains a top-level `biasModel` (version and run id) next to `formulaVersion`.

**Export:** `competency.csv` gains `bias_model` and `task_score_raw`. The analysis README decides, before any data arrives, which score is primary.

**Tests:**
- `shrinkageMatchesTheSpec`
- `aMentorWithTwoCoRatedItemsBarelyMoves`
- `correctionIsClampedTo1And5`
- `itemsWithFewerThanTwoRatingsDoNotCount`
- `emptyModelChangesNoScore` (golden)
- `aKnownModelGivesKnownScores` (golden, hand-worked, including a clamped rating)
- `anEmptyRunBecomesTheCurrentModel`
- `recomputeStoresAModelAndScoresUseIt` (integration)
- `nonAdminCannotSeeTheModel`
- `workerExplanationHasNoRawRating`

**Frontend (Day 2 if short):** the admin competency page shows the corrected rating with the raw one in brackets when they differ, plus the model run.

### Task B2: the collusion report (§4.6, report only). It lives in `scoring`.

**Rule:**
- **What is flagged:** a mentor–worker pair whose co-rated items, 5 or more of them, show the mentor's rating exceeding the mean of the other raters' ratings by more than 1.0 on average.
- **Boundaries:** 4 items are never flagged. A mean excess of exactly 1.0 is not flagged. Compare with an epsilon, as `VciCalculator` does.
- **Inputs:** raw ratings, not corrected ones. Worker ids come from a new bulk method, `EvidenceQueries.workerOfSubmitted()`.

**Endpoint and test:**
- `GET /api/v1/admin/collusion-report` (ADMIN) returns `{mentorProfileId, mentorName, workerProfileId, workerName, items, meanExcess}`, sorted by excess descending.
- The logic is pure and unit-tested at the boundaries.

**Frontend (Day 2 if short):** a section on the backlog page.

### Task B4: the analysis notebook (§8)

Everything goes in `analysis/`. It reads only `competency.csv` and `ratings.csv`.

- **`spearman_cluster_ci(df, n_boot=10000, seed=…)`**
  - Uses rows that have both `task_score` and `practical_test_score`.
  - Computes ρ over the (worker, task) pairs.
  - The 95% percentile CI comes from a **cluster bootstrap that resamples workers**, not pairs, because each worker contributes several pairs.
  - Resamples where ρ is undefined (all ranks tied) are dropped and counted.
  - Returns ρ, the CI, n workers, n pairs and the number of dropped resamples. With fewer than 5 workers or 8 pairs it returns `None`.
- **`weighted_kappa(ratings)`**
  - Takes the first two non-superseded rows that carry a rating on each item, ordered by `assessed_at`.
  - Uses a fixed 5×5 category matrix and quadratic weights.
  - Returns `None` when expected agreement is 1 or there are fewer than 10 items.
- **`decision_agreement(ratings)`:** agreement on APPROVED, REJECTED and NEEDS_MORE between the first two decisions per item, plus how many co-rated items κ had to leave out. κ only covers items both raters approved.
- **Secondary analyses:** ρ on the `n_eff ≥ 3` subset, and a count of tested (worker, task) pairs that have no evidence.
- **`synthetic.py`:** generates exports with a known correlation, worker clustering and rater noise.
- **Tests (pytest):**
  - ρ lands close to the known value and the CI covers it on large synthetic data;
  - perfect agreement on varied ratings gives κ = 1;
  - random ratings give κ ≈ 0;
  - small inputs give `None`;
  - all-identical ratings give κ `None`.
- **Other files:** a notebook, `analysis/README.md` (what each number means; which score is primary; a null result is the result), a pinned `requirements.txt`, and a CI job that runs `pytest analysis/`.

---

## Review focus

1. **Pilot data reaching the public:** a pilot participant's listing, phone or existence visible to a non-admin through any list, by-id, review, skills, rating or booking path. Also listings still pending link on the pilot server.
2. **Clean-up mistakes:** the demo-data clean-up deleting a real or linked row, or DataInitializer bringing demo rows back.
3. **Bias correction changing scores** before a model exists, or a stale model after an empty run.
4. **Misleading statistics:** small-sample results reported as findings, or CIs that ignore clustering.
5. **Turnaround medians:** even counts and empty inputs.
6. **`sort=dailyRate`** still working for public callers.

## Out of scope today

- A phone-side report of FAILED outbox items.
- The 1B deferred minors.
- `/contractors/verified` exposing contractor phones. These are not pilot participants, and the route is admin-only on the pilot server after A1.
