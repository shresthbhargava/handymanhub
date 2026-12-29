# Phase 2 analysis

The pilot asks one question (spec §1 "Success looks like" and §8, Phase 2):

> Does a worker's VCI `task_score` rank-correlate with their blinded practical-test score?

The analysis reads two files from the admin export: `competency.csv` and `ratings.csv`. It
reads nothing else, and it writes nothing back.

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

1. Download `competency.csv` and `ratings.csv` from the admin export and put them in
   `analysis/data/`. That folder, and every `*.csv` under `analysis/`, is gitignored.
   **Never commit an export.** To read the exports from another folder, set
   `HUNARSETU_EXPORT_DIR`.
2. Open `phase2_analysis.ipynb` and run all cells, or run it headless with nbclient.
3. Clear the outputs before committing the notebook. `tests/test_notebook.py` fails if any
   output is committed.

## Pre-registered decisions (2026-12-29)

These were fixed on 2026-12-29, before any pilot data existed. Any change made after data
arrives is a **deviation**. A deviation is recorded here, dated, with its reason, and the
analysis below is still reported as written.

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
   - The analysis uses one `competency.csv`, exported after the last practical test and
     after the last bias-model run. The report gives the file's `bias_model` label.
   - If the label is `none`, no model has run yet and `task_score` equals `task_score_raw`.
     The report then says that the primary result is uncorrected.
3. **Unit of analysis.** The unit is a (worker, task) row of `competency.csv` that has both a
   `task_score` and a `practical_test_score`.
   - Rows with `counted_evidence = 0` are included. They score exactly the prior, 0.5, which
     is what the system would show for them.
   - All trades in the file are pooled. The pilot has one trade.
4. **Primary statistic: Spearman ρ with a 95% cluster-bootstrap CI.**
   - ρ uses average ranks for ties and is computed over the pairs.
   - The CI is a percentile interval (2.5th and 97.5th percentiles) from 10 000 bootstrap
     resamples, with seed `20261229`.
   - Each resample draws **workers** with replacement, and each drawn worker brings all of
     their pairs. A worker's pairs are not independent, so resampling pairs would make the
     interval too narrow.
   - A resample whose ρ is undefined (one column all tied) is dropped and counted. The CI is
     taken over the remaining resamples. If more than 1% are dropped, the result carries a
     warning that the CI may be too narrow.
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
     current means `superseded = false`, they are ordered by `assessed_at`, and they come
     from two different mentors. The first is rater 1 and the second is rater 2.
   - κ uses the exported (raw) ratings, not bias-corrected ones. The correction is itself
     estimated from these disagreements.
   - κ is `None` with fewer than 10 items, or when the expected agreement is 1 (both raters
     gave everything one and the same rating).
   - A rating exists only with `APPROVED`, so κ covers only items that both raters
     approved. It is always reported next to the decision agreement (item 8).
8. **Decision agreement.**
   - This is the share of co-rated items whose first two current decisions agree. A
     co-rated item has two current decisions by two mentors, each `APPROVED`, `REJECTED` or
     `NEEDS_MORE`.
   - It is reported with the 3×3 table and with the number of co-rated items that κ had to
     leave out.
9. **Secondary analyses (pre-declared; none of them replaces the primary).**
   1. The primary statistic with `task_score_raw` in place of `task_score`.
   2. The primary statistic on the subset `n_eff ≥ 3` (with the VCI's tolerance,
      `n_eff ≥ 3 − 1e-9`). This is the evidence strength at which the skill card shows a
      level.
   3. The number of tested (worker, task) pairs with no counted evidence
      (`counted_evidence = 0`), out of all tested pairs.

   If a secondary result disagrees with the primary, the disagreement is reported. It is
   not a reason to promote the secondary result.

## What each number means

| Output | Meaning |
|---|---|
| `rho` | Spearman rank correlation over tested pairs. 1 means the two scores order the pairs identically, 0 means no monotone relation, and −1 means reversed order. |
| `95% cluster-bootstrap CI [a, b]` | The range of ρ supported by resampling workers. Read this, not the point value. |
| `n workers`, `n pairs` | How many workers and how many tested (worker, task) pairs went into that ρ. Always printed, even when there is no ρ. |
| `resamples N, dropped k` | Bootstrap resamples drawn, and how many had an undefined ρ and were left out of the CI. |
| `not reported` | The sample is below the minimum in item 6, or ρ is undefined on the data. **This is not a zero.** |
| `tested pairs with no counted evidence` | Tested pairs whose score is just the prior, 0.5. A high share means the VCI had little to say about the tested tasks. |
| `kappa` | Chance-corrected agreement between two mentors on the 1–5 rating. 1 is perfect, 0 is chance level, and below 0 is worse than chance. Quadratic weights count a 2-step disagreement as 4 times a 1-step one. |
| `exact agreement` | The share of κ's items that both mentors rated identically. |
| `decision agreement` | The share of co-rated items whose first two decisions match. The table shows where they differ. |
| `co-rated items are not in kappa` | Co-rated items where at least one of the two raters did not approve, so there are not two ratings to compare. |
| `bias model` | The model that corrected `task_score` in this file, for example `dev-shrink-1 run 12`, or `none`. |

## Known gaps and caveats

- **Tested tasks with no submitted evidence are not in the export.**
  - `competency.csv` has a row only for a (worker, task) pair with submitted evidence:
    `Competency.forWorker` builds the skill card from evidence. A practical test on a task
    the worker never submitted evidence for therefore has no row.
  - The analysis cannot see such a test. Secondary analysis 9.3 counts only tested pairs
    that have submitted evidence but no counted evidence.
  - Counting the rest needs a change to the export (not made here) or database access.
- **There is no `bias_model.csv` (B1 review, M8).**
  - The export carries only the model's label, in the `bias_model` column. It does not
    carry the per-mentor leniency rows.
  - Reproducing the corrected scores from the files alone is not possible. It needs the
    `bias_model` label plus database access, to read `bias_model_runs` and that run's
    `mentor_leniency` rows by `run_id`.
  - Matching those rows to `mentor_pid` also needs the pseudonym key. The admin endpoint
    `GET /api/v1/admin/bias-model` returns only the current model, by raw mentor profile id.
- **Stored `shrunk` is rounded from the exact value (B1 review, M9).**
  - `BiasCorrection` works in exact fractions. `leniency = Σdev / n` and
    `shrunk = Σdev / (n + 5)` are each rounded once, from their exact values, to 4 decimals
    with HALF_UP.
  - So `shrunk` is **not** computed from the stored, already rounded `leniency`.
  - Recomputing `leniency × n / (n + 5)` from the table can therefore differ from the stored
    `shrunk` in the 4th decimal. Scores use the stored `shrunk`, so use that column.
- **κ uses raw ratings.** It measures how far mentors agree before correction.
- **The percentile interval runs slightly narrow with few workers.**
  - In `tests/test_spearman.py`, 200 synthetic pilots of 25 strongly clustered workers gave
    93.5% coverage for a nominal 95%.
  - A bootstrap of pairs on the same pilots gave 57.5%, which is why workers are resampled.
- **Dropped resamples.** Leaving out resamples with an undefined ρ conditions the interval on
  resamples with variation. The count is always printed, and there is a warning above 1%.
- **Rounding in the export.** `task_score`, `task_score_raw` and `n_eff` are written with 6
  decimals. An `n_eff` within 5e-7 of 3 can therefore land on the other side of the
  threshold than the skill card's own comparison. This affects only secondary analysis 9.2.
- **Both files should come from the same moment.** Export `competency.csv` and `ratings.csv`
  together. Superseded rows stay in `ratings.csv`, marked, and the analysis ignores them.

## Synthetic data

`synthetic.py` draws (worker, task) pairs from a model with a known population Spearman ρ,
`(6/π)·asin(q/2)`, with workers clustered and mentor leniency and rater noise. Its docstring
gives the model. Its files have the export's exact columns, checked against
`PilotExportService.java` by `tests/test_exports.py`. Nothing it produces is a pilot result,
and the notebook says so in the cell that uses it.
