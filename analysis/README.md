# Phase 2 analysis

The pilot asks one question (spec §1 "Success looks like" and §8, Phase 2):

> Does a worker's VCI `task_score` rank-correlate with their blinded practical-test score?

The analysis reads three files from the admin export: `competency.csv`, `ratings.csv` and
`bias_model.csv` **(amended 2026-12-30; was two files)**. It reads nothing else, and it writes
nothing back.

**A null result is the result.** If the interval includes 0, the report says that the pilot
found no evidence of a rank correlation at this sample size. It gives the interval and stops
there. It does not then look for a score, a subset or a statistic that "works". The spec counts
a null result, honestly reported, as success. Faking or shopping for a result is failure.

## Files

| File | What it is |
|---|---|
| `phase2.py` | Loads the exports and computes every statistic. Uses only numpy, scipy and pandas. |
| `synthetic.py` | Builds fake exports with a known answer, for the tests and the notebook's dry run. **Not pilot data.** |
| `phase2_analysis.ipynb` | Calls `phase2.py`. It starts with a synthetic dry run, then analyses the exports in `data/` if they are there. Commit it with outputs cleared. |
| `tests/` | pytest. Checks the statistics on large synthetic data with fixed seeds. |
| `requirements.txt` | Pinned versions for Python 3.13. |

## Running it

```bash
cd analysis
python3.13 -m venv .venv                 # .venv/ is gitignored
.venv/bin/pip install -r requirements.txt
.venv/bin/python -I -m pytest -q         # CI runs: pytest analysis/ -q
```

For the real analysis:

1. Download the three exports from the admin page, one after the other, and put them in
   `analysis/data/`. That folder, and every `*.csv` under `analysis/`, is gitignored. **Never
   commit an export.**
   - The notebook finds them by name: exactly one `*competency*.csv`, one `*ratings*.csv` and
     one `*bias*model*.csv`. The downloads are named `hunarsetu-competency-YYYY-MM-DD.csv`,
     `hunarsetu-ratings-YYYY-MM-DD.csv` and `hunarsetu-bias-model-YYYY-MM-DD.csv`.
   - If one of the three is missing, there are two candidates for any, or their dates differ,
     it stops with an error naming the files. Keep only the analysis file set (item 2 below)
     in the folder.
   - It also stops if `bias_model.csv` is not the run `competency.csv` names (item 2).
   - To read the exports from another folder, set `HUNARSETU_EXPORT_DIR`.
2. Open `phase2_analysis.ipynb` and run all cells, or run it headless with nbclient.
3. Clear the outputs before committing the notebook. `tests/test_notebook.py` fails if any
   output is committed. See "Clearing outputs" below.

### Clearing outputs

`nbconvert` is not in `requirements.txt`. Clear the outputs with nbformat, which is:

```bash
.venv/bin/python -I -c "import nbformat as n; f='phase2_analysis.ipynb'; nb=n.read(f, 4)
for c in nb.cells:
    if c.cell_type == 'code': c.outputs, c.execution_count = [], None
n.write(nb, f)"
```

## Pre-registered decisions (2026-12-29)

These were fixed on 2026-12-29, before any pilot data existed. Items marked **(amended
2026-12-29)** were changed on the same day after a review, and items marked **(amended
2026-12-30)** the day after, with the export changes; both before any pilot data existed. The
amendments are listed at the end of this section. Any change made after data
arrives is a **deviation**. A deviation is recorded in the deviations log below, dated, with
its reason, and the analysis in this section is still reported as written.

1. **Hypothesis.** H1: `task_score` and `practical_test_score` have a positive rank
   correlation over tested (worker, task) pairs. H0: they have none.
2. **Primary score: `task_score`**, which is bias-corrected (`dev-shrink-1`). `task_score_raw`
   is a pre-declared secondary analysis, used as a sensitivity check.
   - Why: spec §4.5 says Phase 2 scoring uses bias-corrected ratings, so the corrected score
     is the score the pilot is testing.
   - Fixing the choice now removes the option of reporting whichever score correlates
     better. On small samples the two can swap places by chance. The notebook's synthetic
     dry run shows this: there the raw score comes out higher, although by construction it
     is the noisier of the two.
   - **The analysis file (amended 2026-12-29).** The analysis uses the first set of exports
     downloaded after 02:00 IST on the day after the last practical test is recorded. The
     nightly bias-model run is at 01:00 IST, so that set carries the model computed after the
     last test.
     - **(amended 2026-12-30)** The set is three files: `competency.csv`, `ratings.csv` and
       `bias_model.csv`, downloaded one after the other on the same date (the notebook
       refuses files whose dates differ). It was a pair before `bias_model.csv` existed.
     - **(amended 2026-12-30)** The download time, the SHA-256 of **all three** files and the
       `bias_model` label are recorded in the deviations log. Each download's
       `EXPORT_DOWNLOADED` audit row holds the server's instant (`exportedAt`) and the SHA-256
       of the body (`sha256`), so the logged hashes can be matched to the server's record.
     - **(amended 2026-12-30) Run match.** `bias_model.csv` holds the current run only, and
       `competency.csv` names its run as `{method} run {run_id}` (for example
       `dev-shrink-1 run 12`). The files are separate downloads, so a run can land between
       them. The analysis refuses a set whose `bias_model.csv` is not exactly the run
       `competency.csv` names: one `run_id`, and `"{method} run {run_id}"` equal to the label.
       A label of `none` goes only with a header-only `bias_model.csv`. On a refusal, download
       all three again; that is not a deviation, but log it.
     - Analysing any other export is a deviation.
     - **(amended 2026-12-29)** The logged bias-model run must have been computed after the last
       practical test was recorded (compare the run's `computedAt` from
       `GET /api/v1/admin/bias-model` with the last test's time). If the 01:00 run did not happen
       that night (server off, job failed), do not use that day's export: wait for the next
       nightly run, or run `POST /api/v1/admin/bias-model/recompute` once, then take the first
       export pair after it, and log why.
     - **(amended 2026-12-29) Times are UTC.** Every time the API returns (`computedAt`, a
       practical test's `conductedAt` and `createdAt`, the ops report's `from`, `to` and
       `biasModelComputedAt`) is a UTC instant ending in `Z`. India is UTC+05:30 all year, so
       the 01:00 IST run is at **19:30Z on the previous calendar day**: the run on the morning
       of 17 March IST has a `computedAt` of `2027-03-16T19:30…Z`.
       - Compare instants, not dates. Do not compare an IST date with the date part of
         `computedAt`: the example run's date part reads 16 March although it ran on 17 March IST.
       - With the last test's `createdAt` (UTC), the run's `computedAt` must be later.
       - With only an IST test date D, the run's `computedAt` must be at or after D at 18:30Z
         (midnight IST at the end of D). The run on the morning after D is at D 19:30Z, which
         passes; the run on the morning of D itself (D−1 at 19:30Z) does not.
     - **(amended 2026-12-29)** The weekly ops report shows when the current model was
       computed (`biasModelComputedAt`, null before the first run; also a CSV row and a line
       on `/admin/report/`). If it is more than 25 hours before the report's `to`, a night was
       missed (the page then says so), and the coordinator can see it without calling the bias-model API.
     - Evidence submitted after a worker's practical-test date is accepted and counted in
       that worker's `task_score`. The VCI is what the system shows at the export moment.
   - If the label is `none`, no model has run yet and `task_score` equals `task_score_raw`.
     The primary line then reads
     `PRIMARY task_score (UNCORRECTED: no bias model has run; equals task_score_raw)`.
3. **Unit of analysis.** The unit is a (worker, task) row of `competency.csv` that has both a
   `task_score` and a `practical_test_score`.
   - Rows with `counted_evidence = 0` are included. Their stored score is the prior, 0.5, and
     the skill card shows "not enough evidence yet" for them. Leaving them out would drop
     exactly the tested tasks where the VCI had nothing to go on, and so flatter it.
   - **(amended 2026-12-29)** All tasks, and all trades in the file, are pooled. The pilot has
     one trade. The pooled ρ therefore includes differences *between* tasks: a VCI that
     only knew which tasks are hard would still correlate. Secondary analysis 9.4 removes
     that part.
   - **(amended 2026-12-29)** A pair that was tested more than once uses its latest test by
     `conducted_at` (ties by id), as `PracticalTests.latestFor` does in the export.
   - **(amended 2026-12-30, #20)** This holds across list versions too, so each list
     version's cohort is analysed from its own pinned export.
   - **(amended 2026-12-29)** Workers who withdraw consent before the export are absent from
     both files. The report gives the number of workers enrolled and the number exported
     ("exported" = distinct `worker_pid` with a `task_score`, the "with a score" count below).
     Withdrawals come from the ops report's `consentWithdrawals` count. The ops report has no
     enrolled-worker count, so that number comes from the coordinator's enrolment record.
   - **(amended 2026-12-29)** The enrolment record is the coordinator's signed enrolment list
     (the consent forms). At the analysis download, log in the deviations log: the record's date
     and its count. The report gives four separate numbers and does not present one as derived
     from another:
     - **enrolled**: workers on the enrolment record;
     - **withdrawn**: consent withdrawals from the first enrolment to the analysis download,
       counted once, at the download **(amended 2026-12-29, before any data; replaces a sum of
       90-day windows, whose edges could count a withdrawal twice or miss it)**:
       - **If the pilot spans 90 days or less** (first enrolment to download): one call,
         `GET /api/v1/admin/ops-report?days=90`, made at the download. Its `consentWithdrawals`
         covers the 90 days up to the call, so the whole pilot.
       - **Otherwise:** this query, run at the download. The start is midnight IST at the
         start of the first enrolment day (from the enrolment record), written in UTC: the day
         before, at 18:30. For a first enrolment on 2 February 2027 that is
         `'2027-02-01 18:30:00'`. The backend stores these times in UTC on the `deploy/vm/`
         set-up (the container's time zone):
         ```sql
         SELECT COUNT(*) FROM consents
         WHERE withdrawn_at IS NOT NULL AND withdrawn_at >= '<the day before the first enrolment> 18:30:00';
         ```
         It counts consent rows, as the ops report does; a withdrawn account is erased and
         cannot consent again, so each row is one worker.
       - Either way, log the number, how it was counted and when. A test account (dry run) whose
         consent was withdrawn in the counted period is subtracted, and logged.
     - **with a score**: distinct `worker_pid` with a `task_score` in `competency.csv`
       **(amended 2026-12-30: a tested pair without evidence now has a row with no score, so
       "in the file" is no longer the same as "with a score")**;
     - **tested**: distinct `worker_pid` with a `practical_test_score`
       **(amended 2026-12-30: now includes tested workers who never submitted evidence, who
       appear only in the new unscored rows)**.
     - A consenting worker who never submitted evidence has no scored row in `competency.csv`, so
       "with a score" can be lower than enrolled minus withdrawn. That difference is reported,
       not explained away.
4. **Primary statistic: Spearman ρ with a 95% cluster-bootstrap CI.**
   - ρ uses average ranks for ties and is computed over the pairs.
   - The CI is a two-sided percentile interval (2.5th and 97.5th percentiles) from 10 000
     bootstrap resamples, with seed `20261229`. **(amended 2026-12-29)** Only two-sided 95%
     intervals are reported, for every ρ in this section; no one-sided interval or other
     level.
   - Each resample draws **workers** with replacement, and each drawn worker brings all of
     their pairs. A worker's pairs are not independent, so resampling pairs would make the
     interval too narrow.
   - A resample whose ρ is undefined (one column all tied) is dropped and counted. The CI is
     taken over the remaining resamples. If more than 1% are dropped, the result carries a
     warning that the CI may be unreliable.
5. **How the result is read.**
   - CI lower bound > 0: evidence of a positive rank correlation.
   - CI includes 0: no evidence of a correlation at this sample size. This is not evidence
     that there is no correlation, and the CI's width says how much was ruled out.
   - CI upper bound < 0: evidence of a negative rank correlation. This is reported as it is.
   - Point ρ, the CI, n workers and n pairs are always reported together. No p-value is
     computed, and no other statistic replaces this one.
6. **Minimum sample for reporting a number at all.**
   - ρ needs at least 5 workers and 8 tested pairs. Below that, the output says
     `not reported`, gives n workers and n pairs, and gives no number.
   - κ needs at least 10 co-rated items. The decision-agreement proportion needs the same.
   - These are the floor for printing a number. They are not an adequate sample. With the
     planned 15–25 apprentices the interval will be wide, and the report says so.
7. **κ definition.**
   - κ is Cohen's κ with quadratic weights, `w_ij = 1 − (i − j)² / 16`, on a fixed 5×5
     matrix of the rating categories 1–5. The matrix is fixed, not limited to the
     categories seen.
   - For each item it compares the first two current assessments that carry a rating:
     current means `superseded = false`, and they come from two different mentors.
   - **(amended 2026-12-29) Rater order.** Raters are ordered by their *current* row's
     `assessed_at`: the earlier one is rater 1 and the later one is rater 2. A mentor who
     revised their assessment is placed by the time of the revision, not of their first
     assessment. Rater 1 and rater 2 are different mentors on different items, so κ
     measures agreement between pairs of mentors in general, not between two fixed people.
   - κ uses the exported (raw) ratings, not bias-corrected ones. The correction is itself
     estimated from these disagreements.
   - κ is `None` with fewer than 10 items, or when the expected agreement is 1 (both raters
     gave everything one and the same rating).
   - A rating exists only with `APPROVED`, so κ covers only items that both raters
     approved. It is always reported next to the decision agreement (item 8).
   - **(amended 2026-12-29)** κ and the decision agreement are **descriptive**. They have no
     interval and test no hypothesis, and their printed lines say so.
8. **Decision agreement.**
   - This is the share of co-rated items whose first two current decisions agree. A
     co-rated item has two current decisions by two mentors, each `APPROVED`, `REJECTED` or
     `NEEDS_MORE`. The order is the same as in item 7.
   - It is reported with the 3×3 table and with the number of co-rated items that κ had to
     leave out.
9. **Secondary analyses (pre-declared; none of them replaces the primary).**
   1. The primary statistic with `task_score_raw` in place of `task_score`.
   2. The primary statistic on the subset `n_eff ≥ 3` (with the VCI's tolerance,
      `n_eff ≥ 3 − 1e-9`). This is the evidence strength at which the skill card shows a
      level.
   3. **(amended 2026-12-29; amended 2026-12-30)** Tested pairs without evidence, out of all
      tested pairs.
      - The primary analysis stays as defined: pairs that have a `task_score`. Restricting it
        to those is correct, since a pair with no score has no VCI to correlate.
      - **(amended 2026-12-30)** The export change has landed: `competency.csv` has a row for
        each tested pair with no submitted evidence. Its `task_score`, `task_score_raw`,
        `bias_model` and `n_eff` are empty and `counted_evidence` is 0. The rows sit in
        trade and task order among the worker's other rows.
      - This item is two counts, both out of all tested pairs:
        - "tested, no submitted evidence": `task_score` is empty. Not in the primary analysis.
        - "tested, submitted but not counted": `counted_evidence = 0` and a `task_score`. These
          score the prior, 0.5, and are in the primary analysis (item 3).
   4. **(added 2026-12-29) Task-stratified ρ.** This is the primary statistic on ranks
      centred within each task, so that differences between tasks drop out.
      - Within each (trade, task), each pair's score and test are given average ranks. Each
        rank becomes `(rank − (n_t + 1)/2) / n_t`, with n_t the task's tested pairs.
        Dividing by n_t keeps a large task from counting quadratically more.
      - ρ is the correlation of the centred ranks, pooled over tasks. A task with one tested
        pair contributes nothing.
      - **(added 2026-12-30) What it estimates, in words.** With no ties, it equals the mean of
        the per-task Spearman ρ, each task weighted by `(n_t² − 1)/n_t`. That weight is close
        to n_t, so every tested pair counts about equally, and a task's ρ counts in
        proportion to its number of tested pairs. With ties the exact form is
        ρ = Σ_t ρ_t·√(S_xt·S_yt) / √(Σ_t S_xt · Σ_t S_yt), where S is a task's sum of squared
        centred, scaled ranks; that is the weighted mean above only when S_xt = S_yt, so with
        ties it is close to, not equal to, that mean. For example, tasks of 200, 20 and 60
        pairs with ρ_t of 0.78, −0.74 and 0.10 give 0.526. Without the division by n_t the
        weights would be `n_t(n_t² − 1)` and the largest task would dominate (0.759).
        `tests/test_stratified.py` checks the equality.
      - It uses the same worker-cluster bootstrap, resampling workers and re-ranking within
        task each time, the same seed (`20261229`), 10 000 resamples and the same minimums.

   If a secondary result disagrees with the primary, the disagreement is reported. It is
   not a reason to promote the secondary result.

### Practical-test task selection (decided 2026-12-29, before any pilot data existed)

**Decision (project owner): a fixed list of tasks per trade.** Every worker in a trade is
tested on the same tasks.

- **Frozen per cohort.** The list for this pilot cohort is written down before the first
  practical test is held, and does not change during the cohort. Changing it mid-cohort would
  mix two different tests in one ρ.
- **Independent of evidence.** The list is chosen from the task catalogue for coverage of the
  trade (a spread of difficulties, and every safety-critical task), not from what any worker
  has submitted or is known to be good at.
- **Recorded (amended 2026-12-30, #19).** The list is kept in the app, not written down by
  hand: the admin makes it and freezes it before the first test, and the app keeps the trade,
  the task codes, when it was frozen and by whom. At the first test under each list version of
  each trade, one line goes in the deviations log: the list id, its version and the SHA-256 of its task codes. ~~Before the
  first test, record in the deviations log: the trade, the task codes on the list, the date the
  list was fixed, and who fixed it. That is version 1 of the list.~~
- **Between cohorts the list may change.** A later cohort can use a revised list (version 2,
  and so on), frozen the same way. Results are only pooled within one list version.
- If an assessor cannot test a listed task for a worker (no materials, safety), that pair is
  missing and the reason is logged; no other task is substituted.

### Amendments (all 2026-12-29, all before any pilot data existed)

1. Pinned the analysis file: the first export pair after 02:00 IST on the day after the
   last practical test, with its download time, SHA-256 and bias-model label logged.
   Evidence submitted after a worker's test date counts (item 2).
2. The primary line is labelled UNCORRECTED when the bias model is `none` (item 2).
3. The pooled ρ includes differences between tasks. Added task-stratified ρ as secondary
   analysis 9.4 (items 3 and 9.4).
4. Item 9.3 is split into two counts once the planned export change lands. Added the open
   item on how test tasks are chosen.
5. κ and the decision agreement are descriptive, with no interval (item 7).
6. Rater order is by the current row's `assessed_at`, and raters vary across items (item 7).
7. Only two-sided 95% intervals (item 4). Repeat tests use the latest `conducted_at`.
   Report enrolled against exported workers (item 3).
8. The dropped-resample warning says "may be unreliable" (item 4). Added the rationale for
   keeping `counted_evidence = 0` rows (item 3).
9. The analysis export must carry a bias-model run computed after the last practical test;
   what to do if the nightly run was missed (item 2).
10. Named the enrolment record and defined the four worker counts reported (item 3).
11. Decided the practical-test task selection: a fixed list per trade, frozen per cohort and
    versioned between cohorts.
12. API times are UTC; how to compare a run's `computedAt` with an IST test date. The ops
    report shows `biasModelComputedAt`, so a missed night is visible (item 2).
13. Withdrawals are counted once at the download: one `days=90` ops report call if the pilot
    spans 90 days or less, otherwise a SQL count on `consents` since the first enrolment. This
    replaces summing 90-day windows (item 3).

### Amendments (2026-12-30, before any pilot data existed)

These came with the export changes (Day 2, task P1). No pilot data existed.

14. The analysis set is three files: `competency.csv`, `ratings.csv` and the new
    `bias_model.csv`, the current bias-model run per mentor (`run_id`, `method`,
    `computed_at`, `items_used`, `mentor_pid`, `n`, `leniency`, `shrunk`). Their dates must
    match (item 2, "Running it").
15. The SHA-256 of all three files is logged. Each download's audit row holds the server's
    instant and the body's SHA-256 (item 2).
16. Run match: the analysis refuses a set whose `bias_model.csv` is not the run
    `competency.csv` names, `"{method} run {run_id}"` (item 2).
17. `competency.csv` has rows for tested pairs with no submitted evidence, so item 9.3 is two
    counts, and "with a score" counts workers with a `task_score` (item 3). The "Known gaps" entries for the missing rows and the missing `bias_model.csv`
    are closed.
18. The estimand of the task-stratified ρ is stated in words (item 9.4).

### Amendment (2026-12-30, before any pilot data existed)

This came with the in-app practical-test lists (Day 3, task T1). It was written before any
pilot data existed: no practical test had been held.

19. The practical-test list is kept in the app. This replaces the hand-written list step in
    "Practical-test task selection".
    - **Made and frozen in the app.** The admin makes each trade's list and freezes it before
      the first practical test. A frozen list never changes. The trade's current list is its
      highest frozen version.
    - **Tests only against the current list.** An assessor can record a test only against
      the trade's current list, for a task on it, and not dated before the minute the list was frozen.
      A trade with no frozen list cannot be tested.
    - **The version is in the export.** Each test row names its list. `competency.csv` has a
      new last column, `practical_test_list_version`, taken from the tested row's own list.
    - **The analysis checks it.** It refuses a tested row whose version is blank (a test
      recorded without the in-app list) and an untested row that has one. Results are only
      pooled within one version: a trade tested under more than one is refused unless
      `version=` chooses one, chosen per trade (`version={trade_code: version}`, `LIST_VERSION`
      in the notebook); a trade left out must have at most one. Choosing one is a deviation,
      logged with its reason. Only that version's tests are then kept. Only the newest version
      in the file can be chosen (#20).
    - **A new version ends a cohort.** Freezing a new version while tests exist under the
      current one needs a confirmation and a reason, and is audited.
    - **One deviations-log line at the first test under each list version of each trade:** the list id, its version and the SHA-256
      of its task codes. The admin's list screen and the `PRACTICAL_TEST_LIST_FROZEN` audit row
      show it as `taskCodesSha256`: the task codes sorted, joined by `\n`, as UTF-8. The trade,
      the codes, when the list was frozen and by whom are kept by the app and the audit row.
    - **Safety-critical tasks.** Freezing a list that leaves out one of the trade's
      safety-critical tasks warns, and the audit row names it, but is not refused. The
      coverage rule above still holds, so leaving one out is a deviation, logged with its
      reason.

### Amendment (2026-12-30, before any pilot data existed)

20. One export per list version's cohort.
    - The export keeps only the latest test of each (worker, task) (`PracticalTests.latestFor`).
      A pair tested again under a later version is no longer in the file under the earlier one.
    - Each cohort is therefore analysed from its own pinned export (amendment 1: the first
      export pair after 02:00 IST on the day after the cohort's last test), and the next list
      version's first test waits until that pair has been downloaded and logged.
    - A later export can analyse only the newest version: the analysis refuses a `version=`
      lower than the highest the file holds for that trade.

### Deviations log

Record the analysis file here when it is downloaded, and any later deviation, dated, with
its reason.

| Date (IST) | What | Detail |
|---|---|---|
| | First practical test of a list version (per trade) | practical-test list id; its version; SHA-256 of its task codes (`taskCodesSha256`) |
| | Analysis files downloaded | download time; SHA-256 of the competency file; SHA-256 of the ratings file; SHA-256 of the bias model file; `bias_model` label |

## What each number means

| Output | Meaning |
|---|---|
| `rho` | Spearman rank correlation over tested pairs. 1 means the two scores order the pairs identically, 0 means no monotone relation, and −1 means reversed order. |
| `95% cluster-bootstrap CI [a, b]` | The range of ρ supported by resampling workers. Read this, not the point value. |
| `n workers`, `n pairs` | How many workers and how many tested (worker, task) pairs went into that ρ. Always printed, even when there is no ρ. |
| `resamples N, dropped k` | Bootstrap resamples drawn, and how many had an undefined ρ and were left out of the CI. |
| `not reported` | The sample is below the minimum in item 6, or ρ is undefined on the data. **This is not a zero.** |
| `tested pairs with no submitted evidence` | Tested pairs with no evidence at all: no `task_score`, so not in the primary analysis. |
| `tested pairs with submitted but no counted evidence` | Tested pairs whose score is just the prior, 0.5. A high share means the VCI had little to say about the tested tasks. |
| `task-stratified` | ρ with differences between tasks removed: does the VCI order workers *within* a task the way the test does? If the pooled ρ is clearly above the stratified one, part of the pooled ρ comes from task difficulty. |
| `(descriptive, no interval)` | κ and the decision agreement describe the sample. They are not estimates with an interval and test nothing. |
| `kappa` | Chance-corrected agreement between two mentors on the 1–5 rating. 1 is perfect, 0 is chance level, and below 0 is worse than chance. Quadratic weights count a 2-step disagreement as 4 times a 1-step one. |
| `exact agreement` | The share of κ's items that both mentors rated identically. |
| `decision agreement` | The share of co-rated items whose first two decisions match. The table shows where they differ. |
| `co-rated items are not in kappa` | Co-rated items where at least one of the two raters did not approve, so there are not two ratings to compare. |
| `bias model` | The model that corrected `task_score` in this file, for example `dev-shrink-1 run 12`; `none` if no model has run (the primary line then says UNCORRECTED); `(no rows)` for an export with no scored row (only a header, or only rows for tested tasks without evidence). |

## Known gaps and caveats

- A booking row keeps its link to a withdrawn worker's listing. The customer knows who they
  hired, so for anyone with database access the row links that person, through the listing
  and profile, to the records kept after withdrawal. A consent version that covers the marketplace must address
  this.

- **(amended 2026-12-30) `bias_model.csv` is not consent-filtered.** It is the current run,
  computed before the export. If a worker withdraws after that run, the run's per-mentor `n`,
  `leniency` and `items_used` still derive partly from that worker's co-rated items until the
  next nightly run, although `ratings.csv` already leaves them out. The corrected `task_score`
  depends on the same run. To avoid it, take the analysis export after a run that follows the
  last withdrawal, or recompute once before downloading, and log it.

- **(updated 2026-12-30) Tested tasks with no submitted evidence are now in the export.**
  They have a row with no scores (item 9.3). This gap is closed.
- **(updated 2026-12-30) `bias_model.csv` now exists (B1 review, M8).**
  - It holds the current run's per-mentor rows, by the same `mentor_pid` as `ratings.csv`, so
    a rating's correction can be read from the files without database access or the key.
  - It holds the current run only. An earlier run's rows still need database access
    (`bias_model_runs` and `mentor_leniency`, by `run_id`). The run-match rule (item 2) makes
    sure the analysis set's file is the run `competency.csv` used.
- **Stored `shrunk` is rounded from the exact value (B1 review, M9).**
  - `BiasCorrection` works in exact fractions. `leniency = Σdev / n` and
    `shrunk = Σdev / (n + 5)` are each rounded once, from their exact values, to 4 decimals
    with HALF_UP.
  - So `shrunk` is **not** computed from the stored, already rounded `leniency`.
  - Recomputing `leniency × n / (n + 5)` from the table can therefore differ from the stored
    `shrunk` in the 4th decimal. Scores use the stored `shrunk`, so use that column.
- **κ uses raw ratings.** It measures how far mentors agree before correction.
- **The percentile interval runs slightly narrow with few workers.**
  - In `tests/test_spearman.py`, 200 synthetic pilots of 25 strongly clustered workers
    (icc 0.8, q 0.5) gave 93.5% coverage for a nominal 95%. The Monte Carlo SE of that
    figure is ±1.5 points.
  - A bootstrap of pairs on the same pilots gave 57.5%. This is why workers are resampled.
  - Under the null, at pilot size, the interval is slightly anti-conservative. With 1 000
    synthetic pilots of 20 workers × 6 tasks at q = 0 and 1 000 resamples each, it covered 0:
    - 93–94.5% of the time across independent runs at icc 0.5 and 0.8 (Monte Carlo SE about
      ±0.8 each). Two runs gave the icc ordering in opposite directions, so the difference
      between icc values is noise, not a trend.
  - So a true null shows a CI excluding 0 about 5.5–7% of the time, against a nominal 5%. A CI
    that only just excludes 0 is weak evidence and is reported as such.
- **Dropped resamples.** Leaving out resamples with an undefined ρ conditions the interval on
  resamples with variation. The count is always printed, and above 1% the line warns that
  the CI may be unreliable.
- **Rounding in the export.** `task_score`, `task_score_raw` and `n_eff` are written with 6
  decimals. An `n_eff` within 5e-7 of 3 can therefore land on the other side of the
  threshold than the skill card's own comparison. This affects only secondary analysis 9.2.
- **(updated 2026-12-30) The three files should come from the same moment.** Download them one
  after the other. The run match catches a bias-model run that lands between the downloads, but
  not a rating or a test recorded between them; the audit rows' `exportedAt` show how far apart
  the downloads were. Superseded rows stay in `ratings.csv`, marked, and the analysis ignores
  them.

## Synthetic data

`synthetic.py` draws (worker, task) pairs from a model with a known population Spearman ρ,
`(6/π)·asin(q/2)`, with workers clustered and mentor leniency and rater noise. Its docstring
gives the model. Its three files have the export's exact columns, checked against
`PilotExportService.java` by `tests/test_exports.py`. With `p_no_evidence` it also writes rows
for tested pairs without evidence, and its `bias_model.csv` is the run its `competency.csv`
names (`synthetic run 1`). Nothing it produces is a pilot result,
and the notebook says so in the cell that uses it.
