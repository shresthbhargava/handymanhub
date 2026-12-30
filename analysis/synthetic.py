"""Synthetic pilot exports with a known answer, for tests and the notebook's dry run.

NOTHING HERE IS PILOT DATA. The files have exactly the export's columns, so the
analysis code runs on them unchanged, but every value is drawn from the model below.

The model, per (worker, task) pair:

    competence c = sqrt(icc)·u_w + sqrt(1 − icc)·v_wt         u, v ~ N(0, 1)
    score      s = sqrt(q)·c + sqrt(1 − q)·e_s                (what the VCI sees)
    test       t = sqrt(q)·c + sqrt(1 − q)·e_t                (what the practical test sees)

The errors e_s and e_t are themselves clustered by worker with the same icc,
so a worker's pairs move together in every term. (s, t) is bivariate normal
with correlation q for every pair, so the population Spearman correlation of
any monotone transforms of s and t is (6/π)·asin(q/2): ``true_spearman(q)``.

The export columns are monotone transforms: task_score = 0.5 + 0.4·tanh(s/2),
and practical_test_score = clip(round(60 + 15·t), 0, 100). Integer rounding
adds ties; its effect on ρ is far below the tests' tolerances (rounding noise
has variance 1/12 against 225). task_score_raw adds the leniency of the
worker's primary mentor, so the uncorrected score correlates less.

Ratings are generated from the same competence with mentor leniency and rater
noise. They are not run through the VCI formula, so task_score is not the VCI
of these ratings: the two files agree in direction only.
"""
from __future__ import annotations

import io
import math
from dataclasses import dataclass

import numpy as np
import pandas as pd

from phase2 import BIAS_MODEL_COLUMNS, COMPETENCY_COLUMNS, RATINGS_COLUMNS

_EPOCH = pd.Timestamp("2027-01-04T09:00:00Z")
_TEST_DAY = "2027-03-15T10:00:00Z"
_RUN_AT = "2027-03-15T19:30:00Z"
METHOD = "synthetic"
RUN_ID = 1
LABEL = f"{METHOD} run {RUN_ID}"  # what competency.csv names, as BiasModel.label() does


def true_spearman(q: float) -> float:
    """Population Spearman ρ of a bivariate normal with Pearson correlation q."""
    return 6 / math.pi * math.asin(q / 2)


@dataclass(frozen=True)
class SyntheticPilot:
    competency_csv: str
    ratings_csv: str
    true_rho: float
    bias_model_csv: str


def _pids(rng: np.random.Generator, n: int) -> list[str]:
    # 16 hex characters, like the export's HMAC pseudonyms. Drawn without
    # replacement from 2^63, so a collision is astronomically unlikely; checked anyway.
    values = rng.choice(2**63 - 1, size=n, replace=False)
    pids = [f"{int(v):016x}" for v in values]
    assert len(set(pids)) == n
    return pids


def _csv(df: pd.DataFrame) -> str:
    out = io.StringIO()
    df.to_csv(out, index=False, lineterminator="\r\n")
    return out.getvalue()


def _clustered(rng, n_workers, n_tasks, icc):
    worker = rng.standard_normal(n_workers)[:, None]
    pair = rng.standard_normal((n_workers, n_tasks))
    return math.sqrt(icc) * worker + math.sqrt(1 - icc) * pair


def generate(n_workers: int = 20, n_tasks: int = 6, q: float = 0.5, icc: float = 0.5, *,
             seed: int, p_tested: float = 1.0, p_uncounted: float = 0.0, n_mentors: int = 6,
             p_second_rater: float = 0.5, rater_noise: float = 0.7, leniency_sd: float = 0.5,
             max_items: int = 3, p_no_evidence: float = 0.0) -> SyntheticPilot:
    """The three exports for n_workers × n_tasks pairs. Same arguments and seed, same files.

    p_uncounted is the share of pairs with submitted evidence of which none
    counted: they score the prior, 0.5. p_no_evidence is the share with no
    submitted evidence at all: a tested one is a row with no scores, as the
    export writes it, an untested one has no row, and neither has ratings.
    """
    if not (0 <= q <= 1 and 0 <= icc < 1):
        raise ValueError("need 0 <= q <= 1 and 0 <= icc < 1")
    rng = np.random.default_rng(seed)
    workers = _pids(rng, n_workers)
    mentors = _pids(rng, n_mentors)
    leniency = rng.normal(0, leniency_sd, n_mentors)
    primary = rng.integers(0, n_mentors, n_workers)  # one primary mentor per worker
    tasks = [f"SYN-T{i + 1:02d}" for i in range(n_tasks)]
    difficulty = rng.integers(1, 4, n_tasks)
    safety = rng.random(n_tasks) < 0.3

    c = _clustered(rng, n_workers, n_tasks, icc)
    s = math.sqrt(q) * c + math.sqrt(1 - q) * _clustered(rng, n_workers, n_tasks, icc)
    t = math.sqrt(q) * c + math.sqrt(1 - q) * _clustered(rng, n_workers, n_tasks, icc)

    score = 0.5 + 0.4 * np.tanh(s / 2)
    raw = 0.5 + 0.4 * np.tanh((s + leniency[primary][:, None]) / 2)
    counted = rng.integers(1, 9, (n_workers, n_tasks))
    n_eff = counted * rng.uniform(0.55, 1.0, (n_workers, n_tasks))
    uncounted = rng.random((n_workers, n_tasks)) < p_uncounted
    # With no counted evidence the VCI is the prior, 0.5, and n_eff is 0.
    score = np.where(uncounted, 0.5, score)
    raw = np.where(uncounted, 0.5, raw)
    counted = np.where(uncounted, 0, counted)
    n_eff = np.where(uncounted, 0.0, n_eff)
    test = np.clip(np.rint(60 + 15 * t), 0, 100).astype(int)
    tested = rng.random((n_workers, n_tasks)) < p_tested
    # Its own generator, so that p_no_evidence = 0 leaves every other draw as it was.
    no_evidence = np.random.default_rng([seed, 1]).random((n_workers, n_tasks)) < p_no_evidence

    w_idx, t_idx = np.meshgrid(np.arange(n_workers), np.arange(n_tasks), indexing="ij")
    w_idx, t_idx = w_idx.ravel(), t_idx.ravel()
    tested_flat = tested.ravel()
    competency = pd.DataFrame({
        "worker_pid": np.asarray(workers)[w_idx],
        "trade_code": "SYN",
        "task_code": np.asarray(tasks)[t_idx],
        "difficulty": difficulty[t_idx],
        "safety_critical": np.where(safety[t_idx], "true", "false"),
        "task_score": [f"{v:.6f}" for v in score.ravel()],
        "task_score_raw": [f"{v:.6f}" for v in raw.ravel()],
        "bias_model": LABEL,
        "n_eff": [f"{v:.6f}" for v in n_eff.ravel()],
        "counted_evidence": counted.ravel(),
        "practical_test_score": np.where(tested_flat, test.ravel().astype(str), ""),
        "practical_test_date": np.where(tested_flat, _TEST_DAY, ""),
        "practical_test_list_version": np.where(tested_flat, "1", ""),
    }, columns=list(COMPETENCY_COLUMNS))
    no_evidence_flat = no_evidence.ravel()
    competency.loc[no_evidence_flat, ["task_score", "task_score_raw", "bias_model", "n_eff"]] = ""
    competency.loc[no_evidence_flat, "counted_evidence"] = 0
    competency = competency.loc[~no_evidence_flat | tested_flat]
    # The export orders rows by worker pseudonym, then by trade and task code.
    competency = competency.sort_values(["worker_pid", "trade_code", "task_code"], kind="stable")

    ratings = _ratings(rng, workers, tasks, mentors, leniency, primary, c, w_idx, t_idx,
                       p_second_rater, rater_noise, max_items)
    without = set(zip(np.asarray(workers)[w_idx[no_evidence_flat]], np.asarray(tasks)[t_idx[no_evidence_flat]]))
    ratings = ratings.loc[[pair not in without for pair in zip(ratings["worker_pid"], ratings["task_code"])]]
    return SyntheticPilot(_csv(competency), _csv(ratings), true_spearman(q),
                          _csv(_bias_model(ratings, mentors, leniency)))


def _bias_model(ratings: pd.DataFrame, mentors, leniency) -> pd.DataFrame:
    """One run: each mentor with co-rated items, their true leniency and n, shrunk by n / (n + 5).

    The shape of bias_model.csv only; it is not computed from the ratings the
    way BiasCorrection is.
    """
    co_rated = ratings.loc[ratings["assignment_reason"] == "SECOND_RATER", "evidence_pid"].unique()
    n = ratings.loc[ratings["evidence_pid"].isin(co_rated)].groupby("mentor_pid")["evidence_pid"].nunique()
    true = dict(zip(mentors, leniency))
    model = pd.DataFrame({"mentor_pid": n.index, "n": n.to_numpy()})
    model["leniency"] = [f"{true[m]:.4f}" for m in model["mentor_pid"]]
    model["shrunk"] = [f"{true[m] * k / (k + 5):.4f}" for m, k in zip(model["mentor_pid"], model["n"])]
    model = model.assign(run_id=RUN_ID, method=METHOD, computed_at=_RUN_AT, items_used=len(co_rated))
    return model.sort_values("mentor_pid")[list(BIAS_MODEL_COLUMNS)]


def _ratings(rng, workers, tasks, mentors, leniency, primary, c, w_idx, t_idx,
             p_second_rater, rater_noise, max_items) -> pd.DataFrame:
    n_mentors = len(mentors)
    items_per_pair = rng.integers(1, max_items + 1, len(w_idx))
    item_w = np.repeat(w_idx, items_per_pair)
    item_t = np.repeat(t_idx, items_per_pair)
    n_items = len(item_w)
    evidence = _pids(rng, n_items)
    quality = c[item_w, item_t] + rng.normal(0, 0.5, n_items)
    first = primary[item_w]
    # A second rater is any other mentor, never the primary one.
    second = (first + rng.integers(1, n_mentors, n_items)) % n_mentors if n_mentors > 1 else first
    has_second = (rng.random(n_items) < p_second_rater) & (n_mentors > 1)
    start = _EPOCH + pd.to_timedelta(rng.integers(0, 60 * 24 * 3600, n_items), unit="s")

    rows = []
    for rater, reason, offset, present in ((first, "PRIMARY", 3600, np.ones(n_items, bool)),
                                           (second, "SECOND_RATER", 2 * 86400, has_second)):
        idx = np.flatnonzero(present)
        m = rater[idx]
        rating = np.clip(np.rint(3 + quality[idx] + leniency[m]
                                 + rng.normal(0, rater_noise, len(idx))), 1, 5).astype(int)
        draw = rng.random(len(idx))
        decision = np.where(draw < 0.85, "APPROVED", np.where(draw < 0.93, "NEEDS_MORE", "REJECTED"))
        at = start[idx] + pd.to_timedelta(offset + rng.integers(0, 3600, len(idx)), unit="s")
        rows.append(pd.DataFrame({
            "item": idx, "mentor": m, "reason": reason, "decision": decision,
            "rating": np.where(decision == "APPROVED", rating.astype(str), ""),
            "confidence": rng.integers(3, 6, len(idx)), "at": at, "superseded": "false"}))
    df = pd.concat(rows, ignore_index=True)

    # About 5% of assessments are later replaced by the same mentor: the old row
    # stays, marked superseded, and the new one comes an hour later.
    redo = df[rng.random(len(df)) < 0.05].copy()
    df.loc[redo.index, "superseded"] = "true"
    redo["at"] = redo["at"] + pd.Timedelta(hours=1)
    redo["decision"] = "APPROVED"
    redo["rating"] = np.clip(redo["rating"].replace("", "3").astype(int)
                             + rng.integers(-1, 2, len(redo)), 1, 5).astype(str)
    df = pd.concat([df, redo], ignore_index=True)

    out = pd.DataFrame({
        "evidence_pid": np.asarray(evidence)[df["item"]],
        "worker_pid": np.asarray(workers)[item_w[df["item"]]],
        "task_code": np.asarray(tasks)[item_t[df["item"]]],
        "capture_mode": np.where(rng.random(len(df)) < 0.7, "SELF", "ASSISTED"),
        "mentor_pid": np.asarray(mentors)[df["mentor"]],
        "assignment_reason": df["reason"].to_numpy(),
        "decision": df["decision"].to_numpy(),
        "rating": df["rating"].to_numpy(),
        "confidence": df["confidence"].to_numpy(),
        "assessed_at": df["at"].dt.strftime("%Y-%m-%dT%H:%M:%SZ").to_numpy(),
        "superseded": df["superseded"].to_numpy(),
        "_at": df["at"].to_numpy(),
    })
    # The export sorts by evidence pseudonym, each item's ratings oldest first.
    out = out.sort_values(["evidence_pid", "_at"], kind="stable").drop(columns="_at")
    return out[list(RATINGS_COLUMNS)]
