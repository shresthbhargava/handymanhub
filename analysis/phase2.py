"""Phase 2 pilot analysis: does the VCI rank-correlate with blinded practical tests?

Reads only the two pilot exports, ``competency.csv`` and ``ratings.csv``, as
``PilotExportService`` writes them. Every function here is a pure function of
those rows. See README.md for what each number means and which one is primary.
"""
from __future__ import annotations

from dataclasses import dataclass

import numpy as np
import pandas as pd
from scipy.stats import rankdata

COMPETENCY_COLUMNS = (
    "worker_pid", "trade_code", "task_code", "difficulty", "safety_critical",
    "task_score", "task_score_raw", "bias_model", "n_eff", "counted_evidence",
    "practical_test_score", "practical_test_date",
)

RATINGS_COLUMNS = (
    "evidence_pid", "worker_pid", "task_code", "capture_mode", "mentor_pid",
    "assignment_reason", "decision", "rating", "confidence", "assessed_at", "superseded",
)

_TEXT = {"worker_pid", "trade_code", "task_code", "bias_model", "evidence_pid",
         "capture_mode", "mentor_pid", "assignment_reason", "decision"}


def _read(source, columns: tuple[str, ...], name: str) -> pd.DataFrame:
    # Everything is read as text first, so that nothing is guessed: each column
    # is then converted on purpose, and a cell that does not convert is an error.
    df = pd.read_csv(source, dtype=str, keep_default_na=False, na_values=[""])
    if tuple(df.columns) != columns:
        missing = [c for c in columns if c not in df.columns]
        extra = [c for c in df.columns if c not in columns]
        raise ValueError(f"{name}: columns differ from the export. Missing {missing}, "
                         f"unexpected {extra}; expected exactly {list(columns)}")
    return df


def _booleans(df: pd.DataFrame, column: str) -> None:
    values = df[column]
    unknown = sorted(set(values.dropna()) - {"true", "false"})
    if unknown or values.isna().any():
        raise ValueError(f"{column}: expected true or false, found {unknown or 'an empty cell'}")
    df[column] = values == "true"


def _numbers(df: pd.DataFrame, columns: list[str]) -> None:
    for column in columns:
        df[column] = pd.to_numeric(df[column], errors="raise")


def _instants(df: pd.DataFrame, column: str) -> None:
    df[column] = pd.to_datetime(df[column], utc=True, format="ISO8601")


def load_competency(source) -> pd.DataFrame:
    """competency.csv: one row per worker and task that has submitted evidence."""
    df = _read(source, COMPETENCY_COLUMNS, "competency.csv")
    _booleans(df, "safety_critical")
    _numbers(df, ["difficulty", "task_score", "task_score_raw", "n_eff", "counted_evidence",
                  "practical_test_score"])
    _instants(df, "practical_test_date")
    return df


def load_ratings(source) -> pd.DataFrame:
    """ratings.csv: one row per assessment of submitted evidence, superseded ones too."""
    df = _read(source, RATINGS_COLUMNS, "ratings.csv")
    _booleans(df, "superseded")
    _numbers(df, ["rating", "confidence"])
    _instants(df, "assessed_at")
    return df


# ---------------------------------------------------------------------------
# Primary statistic: Spearman ρ with a cluster-bootstrap CI
# ---------------------------------------------------------------------------

MIN_WORKERS = 5
MIN_PAIRS = 8
DEFAULT_SEED = 20261229  # pre-registered in README.md; do not change it to move a CI


@dataclass(frozen=True)
class RhoResult:
    """ρ over (worker, task) pairs and its 95% percentile cluster-bootstrap CI.

    n_dropped resamples had an undefined ρ (every rank tied in one column) and
    are not in the CI; the CI is the percentiles of the n_boot − n_dropped others.
    """
    score: str
    rho: float
    ci_low: float
    ci_high: float
    n_workers: int
    n_pairs: int
    n_boot: int
    n_dropped: int


def _spearman(x: np.ndarray, y: np.ndarray) -> float:
    """Spearman ρ with average ranks for ties; NaN when either column is constant."""
    if np.ptp(x) == 0 or np.ptp(y) == 0:
        return float("nan")
    a = rankdata(x)
    b = rankdata(y)
    a -= a.mean()
    b -= b.mean()
    return float(a @ b / np.sqrt((a @ a) * (b @ b)))


def tested_pairs(df: pd.DataFrame, score: str = "task_score") -> pd.DataFrame:
    """The (worker, task) rows that have both the score and a practical-test score."""
    return df.loc[df[score].notna() & df["practical_test_score"].notna(),
                  ["worker_pid", score, "practical_test_score"]]


def sample_size(df: pd.DataFrame, score: str = "task_score") -> tuple[int, int]:
    """(n workers, n pairs) that spearman_cluster_ci would use. Print it always."""
    pairs = tested_pairs(df, score)
    return int(pairs["worker_pid"].nunique()), int(len(pairs))


def spearman_cluster_ci(df: pd.DataFrame, n_boot: int = 10000, seed: int = DEFAULT_SEED,
                        score: str = "task_score") -> RhoResult | None:
    """Spearman ρ between ``score`` and practical_test_score over tested pairs.

    The CI resamples workers with replacement, each bringing all of their
    pairs, because a worker's pairs are not independent of each other.
    Returns None with fewer than MIN_WORKERS workers or MIN_PAIRS pairs, or
    when ρ is undefined on the data itself.
    """
    pairs = tested_pairs(df, score)
    n_workers, n_pairs = sample_size(df, score)
    if n_workers < MIN_WORKERS or n_pairs < MIN_PAIRS:
        return None
    x = pairs[score].to_numpy(dtype=float)
    y = pairs["practical_test_score"].to_numpy(dtype=float)
    rho = _spearman(x, y)
    if np.isnan(rho):
        return None

    codes, _ = pd.factorize(pairs["worker_pid"], sort=True)
    rows_of = [np.flatnonzero(codes == w) for w in range(n_workers)]
    rng = np.random.default_rng(seed)
    draws = rng.integers(0, n_workers, size=(n_boot, n_workers))
    boot = np.empty(n_boot)
    for i, drawn in enumerate(draws):
        rows = np.concatenate([rows_of[w] for w in drawn])
        boot[i] = _spearman(x[rows], y[rows])
    kept = boot[~np.isnan(boot)]
    n_dropped = n_boot - len(kept)
    if len(kept) == 0:
        return None
    low, high = np.percentile(kept, [2.5, 97.5])
    return RhoResult(score, rho, float(low), float(high), n_workers, n_pairs, n_boot, n_dropped)
