"""Phase 2 pilot analysis: does the VCI rank-correlate with blinded practical tests?

Reads only the three pilot exports, ``competency.csv``, ``ratings.csv`` and
``bias_model.csv``, as ``PilotExportService`` writes them. Every function here is a pure function of
those rows. See README.md for what each number means and which one is primary.
"""
from __future__ import annotations

import re
from dataclasses import dataclass, field
from pathlib import Path

import numpy as np
import pandas as pd
from scipy.stats import rankdata

COMPETENCY_COLUMNS = (
    "worker_pid", "trade_code", "task_code", "difficulty", "safety_critical",
    "task_score", "task_score_raw", "bias_model", "n_eff", "counted_evidence",
    "practical_test_score", "practical_test_date", "practical_test_list_version",
)

RATINGS_COLUMNS = (
    "evidence_pid", "worker_pid", "task_code", "capture_mode", "mentor_pid",
    "assignment_reason", "decision", "rating", "confidence", "assessed_at", "superseded",
)

BIAS_MODEL_COLUMNS = (
    "run_id", "method", "computed_at", "items_used", "mentor_pid", "n", "leniency", "shrunk",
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


_EXPORTS = (("competency", "*competency*.csv"), ("ratings", "*ratings*.csv"),
            ("bias model", "*bias*model*.csv"))
_DATE = re.compile(r"\d{4}-\d{2}-\d{2}")


def find_exports(folder) -> tuple[Path, Path, Path] | None:
    """The (competency, ratings, bias model) export files in folder, or None if it has none.

    The admin page downloads them as hunarsetu-competency-YYYY-MM-DD.csv,
    hunarsetu-ratings-YYYY-MM-DD.csv and hunarsetu-bias-model-YYYY-MM-DD.csv;
    the server names them competency.csv, ratings.csv and bias_model.csv. Some
    but not all of the three, more than one candidate for any, or files that do
    not carry the same date (a dated name and a plain one differ too) is an
    error: the analysis must not guess which files are the analysis set.
    """
    folder = Path(folder)
    if not folder.is_dir():
        return None
    found = {kind: sorted(folder.glob(pattern)) for kind, pattern in _EXPORTS}
    if not any(found.values()):
        return None
    for (kind, pattern), paths in zip(_EXPORTS, found.values()):
        if len(paths) != 1:
            names = [p.name for p in paths] or "none"
            raise ValueError(f"{folder}: expected exactly one {pattern} ({kind}), found {names}")
    files = tuple(paths[0] for paths in found.values())
    dates = {f.name: (_DATE.findall(f.name) or [None])[-1] for f in files}
    if len(set(dates.values())) != 1:
        raise ValueError(f"{folder}: the three exports must carry the same date, found {dates}")
    return files


def load_exports(paths, version: int | dict[str, int] | None = None) -> tuple[pd.DataFrame, pd.DataFrame, pd.DataFrame]:
    """(competency, ratings, bias model), as find_exports gives them, once check_same_run passes.

    version is the practical-test list version to analyse; see load_competency.
    """
    competency_path, ratings_path, bias_model_path = paths
    competency = load_competency(competency_path, version=version)
    model = load_bias_model(bias_model_path)
    check_same_run(competency, model)
    return competency, load_ratings(ratings_path), model


def load_competency(source, version: int | dict[str, int] | None = None) -> pd.DataFrame:
    """competency.csv: one row per worker and task with submitted evidence or a practical test.

    A tested task without submitted evidence has empty task_score, task_score_raw,
    bias_model and n_eff, and counted_evidence 0.

    Every tested row names the practical-test list version it was recorded under
    (README amendment 19). Results are only pooled within one version: a trade
    tested under more than one is refused unless ``version`` chooses its newest,
    either one number for every tested trade or {trade_code: version}, where a
    trade left out must have at most one. Then only that version's tests are
    kept; a row of another version keeps its evidence and loses its test, and a
    row that was only that test is dropped. An earlier version is refused: the
    export keeps only the latest test of a pair, so its cohort is analysed from
    the file downloaded before the next version's first test (amendment 20).
    """
    df = _read(source, COMPETENCY_COLUMNS, "competency.csv")
    _booleans(df, "safety_critical")
    _numbers(df, ["difficulty", "task_score", "task_score_raw", "n_eff", "counted_evidence",
                  "practical_test_score"])
    _instants(df, "practical_test_date")
    _list_versions(df)
    return _one_list_version(df, version)


_VERSION = "practical_test_list_version"
_TEST = ["practical_test_score", "practical_test_date", _VERSION]


def _list_versions(df: pd.DataFrame) -> None:
    cells = df[_VERSION]
    odd = sorted(set(cells.dropna()[~cells.dropna().str.fullmatch(r"[1-9]\d*")]))
    if odd:
        raise ValueError(f"{_VERSION}: expected a whole number from 1, found {odd}")
    tested = df["practical_test_score"].notna()
    if (tested & cells.isna()).any():
        raise ValueError(f"{_VERSION}: {int((tested & cells.isna()).sum())} tested rows have no list version. "
                         "They were recorded without the in-app list, so which tasks the cohort was tested "
                         "on is unknown")
    if (~tested & cells.notna()).any():
        raise ValueError(f"{_VERSION}: {int((~tested & cells.notna()).sum())} untested rows have a list version")
    df[_VERSION] = pd.to_numeric(cells).astype("Int64")


def _one_list_version(df: pd.DataFrame, version: int | dict[str, int] | None) -> pd.DataFrame:
    tested = df[_VERSION].notna()
    by_trade = {trade: sorted(int(v) for v in versions.unique())
                for trade, versions in df.loc[tested, _VERSION].groupby(df.loc[tested, "trade_code"])}
    if version is None:
        version = {}
    chosen = version if isinstance(version, dict) else dict.fromkeys(by_trade, version)
    mixed = {trade: versions for trade, versions in by_trade.items() if trade not in chosen and len(versions) > 1}
    if mixed:
        trades = "; ".join(f"{trade} under versions {versions}" for trade, versions in sorted(mixed.items()))
        raise ValueError(f"{_VERSION}: practical tests are only pooled within one list version, but "
                         f"{trades}. Only the newest can be chosen, with version={{trade_code: version}}")
    lacking = sorted(f"version {v} in {trade}" for trade, v in chosen.items() if v not in by_trade.get(trade, []))
    if lacking or (not by_trade and version != {}):
        raise ValueError(f"{_VERSION}: no practical test under list "
                         f"{', '.join(lacking) or f'version {version} in this file'}")
    # The export keeps only the latest test of a (worker, task), so under an earlier
    # version the pairs tested again are missing from this file.
    older = [f"this file's tests for {trade} are under v{max(by_trade[trade])}"
             for trade, v in sorted(chosen.items()) if v < max(by_trade[trade])]
    if older:
        raise ValueError(f"{_VERSION}: {', '.join(older)}; a cohort's analysis file must be downloaded before "
                         "the next version's first test")
    if not chosen:
        return df
    df = df.copy()
    wanted = df["trade_code"].map(chosen).astype("Int64")
    other = (tested & wanted.notna() & (df[_VERSION] != wanted)).fillna(False).astype(bool)
    df.loc[other, _TEST] = pd.NA
    # A row that was only another version's test now has neither a score nor a test.
    df = df.loc[~(other & df["task_score"].isna())]
    return df.reset_index(drop=True)


def load_bias_model(source) -> pd.DataFrame:
    """bias_model.csv: the current run's per-mentor rows, or header only before the first run.

    A run with no mentors is one row whose mentor_pid, n, leniency and shrunk are empty.
    """
    df = _read(source, BIAS_MODEL_COLUMNS, "bias_model.csv")
    _numbers(df, ["run_id", "items_used", "n", "leniency", "shrunk"])
    _instants(df, "computed_at")
    return df


def load_ratings(source) -> pd.DataFrame:
    """ratings.csv: one row per assessment of submitted evidence, superseded ones too."""
    df = _read(source, RATINGS_COLUMNS, "ratings.csv")
    _booleans(df, "superseded")
    _numbers(df, ["rating", "confidence"])
    _instants(df, "assessed_at")
    unknown = sorted(set(df["decision"].dropna()) - set(DECISIONS))
    if unknown or df["decision"].isna().any():
        raise ValueError(f"decision: expected one of {list(DECISIONS)}, found {unknown or 'an empty cell'}")
    rated = df["rating"].dropna()
    outside = sorted(set(rated[~rated.isin(CATEGORIES)]))
    if outside:
        raise ValueError(f"rating: expected a whole number 1-5 or blank, found {outside}")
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
    x = pairs[score].to_numpy(dtype=float)
    y = pairs["practical_test_score"].to_numpy(dtype=float)
    return _cluster_bootstrap(pairs, score, lambda rows: _spearman(x[rows], y[rows]), n_boot, seed)


def _centred_task_ranks(values: np.ndarray, tasks: np.ndarray) -> np.ndarray:
    """Each value's average rank within its task, divided by the task's size, minus the task mean.

    (rank − (n_t + 1)/2) / n_t: dividing by n_t puts every task on the same
    scale, so a task with more pairs does not count quadratically more.
    """
    n = len(values)
    order = np.lexsort((values, tasks))
    g, v = tasks[order], values[order]
    position = np.arange(n)
    new_task = np.r_[True, g[1:] != g[:-1]]
    new_block = new_task | np.r_[True, v[1:] != v[:-1]]  # a run of tied values in one task
    block = np.cumsum(new_block) - 1
    block_start = position[new_block]
    block_end = np.r_[block_start[1:], n]
    task = np.cumsum(new_task) - 1
    task_start = position[new_task]
    task_size = np.diff(np.r_[task_start, n])
    rank = (block_start + block_end - 1)[block] / 2 - task_start[task] + 1
    size = task_size[task]
    out = np.empty(n)
    out[order] = (rank - (size + 1) / 2) / size
    return out


def _stratified(x: np.ndarray, y: np.ndarray, tasks: np.ndarray) -> float:
    a = _centred_task_ranks(x, tasks)
    b = _centred_task_ranks(y, tasks)
    aa, bb = a @ a, b @ b
    if aa <= 1e-15 or bb <= 1e-15:
        return float("nan")
    return float(a @ b / np.sqrt(aa * bb))


def stratified_spearman_cluster_ci(df: pd.DataFrame, n_boot: int = 10000, seed: int = DEFAULT_SEED,
                                   score: str = "task_score") -> RhoResult | None:
    """Like spearman_cluster_ci, but on ranks centred within each task.

    Pooled ρ also rewards a score that only knows which tasks are hard: if
    hard tasks get low VCIs and low test scores, ρ is positive even when the
    VCI orders no workers within any task. This version removes that between-
    task part. Same worker-cluster bootstrap, seed and minimums; each resample
    re-ranks within task.
    """
    pairs = df.loc[df[score].notna() & df["practical_test_score"].notna(),
                   ["worker_pid", "trade_code", "task_code", score, "practical_test_score"]]
    x = pairs[score].to_numpy(dtype=float)
    y = pairs["practical_test_score"].to_numpy(dtype=float)
    tasks, _ = pd.factorize(pairs["trade_code"] + "/" + pairs["task_code"])
    return _cluster_bootstrap(pairs, score, lambda rows: _stratified(x[rows], y[rows], tasks[rows]),
                              n_boot, seed)


def _cluster_bootstrap(pairs: pd.DataFrame, score: str, statistic, n_boot: int, seed: int) -> RhoResult | None:
    n_workers, n_pairs = int(pairs["worker_pid"].nunique()), len(pairs)
    if n_workers < MIN_WORKERS or n_pairs < MIN_PAIRS:
        return None
    rho = statistic(np.arange(n_pairs))
    if np.isnan(rho):
        return None
    codes, _ = pd.factorize(pairs["worker_pid"], sort=True)
    rows_of = [np.flatnonzero(codes == w) for w in range(n_workers)]
    rng = np.random.default_rng(seed)
    draws = rng.integers(0, n_workers, size=(n_boot, n_workers))
    boot = np.empty(n_boot)
    for i, drawn in enumerate(draws):
        boot[i] = statistic(np.concatenate([rows_of[w] for w in drawn]))
    kept = boot[~np.isnan(boot)]
    n_dropped = n_boot - len(kept)
    if len(kept) == 0:
        return None
    low, high = np.percentile(kept, [2.5, 97.5])
    return RhoResult(score, rho, float(low), float(high), n_workers, n_pairs, n_boot, n_dropped)


# ---------------------------------------------------------------------------
# Inter-rater agreement
# ---------------------------------------------------------------------------

CATEGORIES = (1, 2, 3, 4, 5)
DECISIONS = ("APPROVED", "REJECTED", "NEEDS_MORE")
MIN_ITEMS = 10
# Quadratic disagreement weights on the fixed 1-5 scale: (i − j)² / 4².
_DISAGREEMENT = np.subtract.outer(np.arange(5), np.arange(5)) ** 2 / 16.0


def _first_two(ratings: pd.DataFrame, rated_only: bool) -> pd.DataFrame:
    """Per item, its first two current assessments by assessed_at, by two mentors.

    Current means not superseded. With rated_only, only rows that carry a rating
    (decision APPROVED) take part. Items with fewer than two such rows are left out.
    Columns of the result: <column>_1 for the first, <column>_2 for the second.
    """
    current = ratings.loc[~ratings["superseded"]]
    if rated_only:
        current = current.loc[current["rating"].notna()]
    current = current.sort_values(["evidence_pid", "assessed_at"], kind="stable")
    # A mentor's later current row on the same item cannot happen through the
    # API (a re-assessment supersedes the earlier one); guard against it anyway.
    current = current.drop_duplicates(["evidence_pid", "mentor_pid"], keep="first")
    position = current.groupby("evidence_pid").cumcount()
    first = current.loc[position == 0].set_index("evidence_pid")
    second = current.loc[position == 1].set_index("evidence_pid")
    return first.join(second, how="inner", suffixes=("_1", "_2"))


@dataclass(frozen=True)
class KappaResult:
    """Quadratic-weighted Cohen's κ between each item's first and second rater.

    observed and expected are weighted agreements, 1 − Σw·p; exact_agreement
    is the share of items rated identically. table is the 5×5 count matrix.
    """
    kappa: float
    n_items: int
    observed: float
    expected: float
    exact_agreement: float
    table: pd.DataFrame = field(compare=False, repr=False)


def weighted_kappa(ratings: pd.DataFrame) -> KappaResult | None:
    """κ on the ratings, so only on items both raters approved (a rating needs APPROVED).

    None with fewer than MIN_ITEMS co-rated items, or when the expected
    agreement is 1 (both raters gave one and the same rating to everything).
    """
    both = _first_two(ratings, rated_only=True)
    n = len(both)
    if n < MIN_ITEMS:
        return None
    a = both["rating_1"].to_numpy(dtype=float)
    b = both["rating_2"].to_numpy(dtype=float)
    for values in (a, b):
        if not np.isin(values, CATEGORIES).all():
            raise ValueError(f"ratings must be whole numbers 1-5, found {sorted(set(values) - set(CATEGORIES))}")
    counts = np.zeros((5, 5))
    np.add.at(counts, (a.astype(int) - 1, b.astype(int) - 1), 1)
    p = counts / n
    chance = np.outer(p.sum(axis=1), p.sum(axis=0))
    observed_disagreement = float((_DISAGREEMENT * p).sum())
    expected_disagreement = float((_DISAGREEMENT * chance).sum())
    if expected_disagreement <= 1e-12:
        return None
    table = pd.DataFrame(counts.astype(int), index=pd.Index(CATEGORIES, name="first rater"),
                         columns=pd.Index(CATEGORIES, name="second rater"))
    return KappaResult(1 - observed_disagreement / expected_disagreement, n,
                       1 - observed_disagreement, 1 - expected_disagreement,
                       float(np.trace(counts) / n), table)


@dataclass(frozen=True)
class DecisionAgreement:
    """How often an item's first two decisions agree (APPROVED, REJECTED, NEEDS_MORE).

    n_items counts co-rated items: two current decisions by two mentors.
    left_out_of_kappa is how many of them κ could not use, because it needs
    two ratings and a rating comes only with APPROVED. agreement is None under
    MIN_ITEMS items; the counts are still there.
    """
    n_items: int
    n_agree: int
    agreement: float | None
    left_out_of_kappa: int
    table: pd.DataFrame = field(compare=False, repr=False)


def decision_agreement(ratings: pd.DataFrame) -> DecisionAgreement:
    both = _first_two(ratings, rated_only=False)
    n = len(both)
    agree = int((both["decision_1"] == both["decision_2"]).sum())
    in_kappa = len(_first_two(ratings, rated_only=True))
    table = (pd.crosstab(pd.Categorical(both["decision_1"], categories=DECISIONS),
                         pd.Categorical(both["decision_2"], categories=DECISIONS),
                         dropna=False)
             .rename_axis(index="first decision", columns="second decision"))
    return DecisionAgreement(n, agree, agree / n if n >= MIN_ITEMS else None, n - in_kappa, table)


# ---------------------------------------------------------------------------
# Pre-declared secondary analyses (README.md, "Pre-registered decisions")
# ---------------------------------------------------------------------------

MIN_N_EFF = 3
_N_EFF_TOLERANCE = 1e-9  # VciCalculator shows a level from n_eff >= 3 − 1e-9
DROPPED_WARNING_SHARE = 0.01


def strong(df: pd.DataFrame) -> pd.Series:
    """Rows whose evidence is strong enough for the skill card to show a level."""
    return df["n_eff"] >= MIN_N_EFF - _N_EFF_TOLERANCE


def rho_where_strong(df: pd.DataFrame, n_boot: int = 10000, seed: int = DEFAULT_SEED) -> RhoResult | None:
    """The primary statistic on the n_eff >= 3 subset only."""
    return spearman_cluster_ci(df.loc[strong(df)], n_boot=n_boot, seed=seed)


@dataclass(frozen=True)
class TestedWithoutEvidence:
    """Tested (worker, task) pairs, and two kinds of them without counted evidence (item 9.3).

    n_no_submitted_evidence: no submitted evidence at all. Their row has no
    task_score, so the primary analysis, which needs one, leaves them out.
    n_submitted_not_counted: evidence submitted but none counted. They score
    exactly the prior, 0.5, and are in the primary analysis.
    """
    n_tested: int
    n_no_submitted_evidence: int
    n_submitted_not_counted: int


def tested_without_evidence(df: pd.DataFrame) -> TestedWithoutEvidence:
    tested = df["practical_test_score"].notna()
    scored = df["task_score"].notna()
    return TestedWithoutEvidence(int(tested.sum()), int((tested & ~scored).sum()),
                                 int((tested & scored & (df["counted_evidence"] == 0)).sum()))


NO_ROWS = "(no rows)"
NO_MODEL = "none"  # BiasModel.NONE: no run yet, so task_score equals task_score_raw


def bias_model(df: pd.DataFrame) -> str:
    """The bias model that corrected task_score; the export uses one per file.

    Only rows with a score name it: a tested pair without evidence has an empty
    bias_model. A file in which no row names one (header only, or only such
    pairs) gives NO_ROWS.
    """
    labels = df["bias_model"].dropna().unique()
    if len(labels) == 0:
        return NO_ROWS
    if len(labels) != 1:
        raise ValueError(f"competency.csv should name one bias model, found {sorted(labels)}")
    return str(labels[0])


def check_same_run(competency: pd.DataFrame, model: pd.DataFrame) -> None:
    """Refuses a competency.csv and a bias_model.csv that are not of the same bias model run.

    The files are separate downloads, and the nightly run may land between them.
    competency.csv names its run "{method} run {run_id}"; bias_model.csv must be
    exactly that run. "none" (no run yet) goes only with a header-only
    bias_model.csv. A competency.csv whose rows name no model is not checked.
    """
    label = bias_model(competency)
    if label == NO_ROWS:
        return
    runs = model[["run_id", "method"]].drop_duplicates()
    if len(runs) > 1:
        raise ValueError(f"bias_model.csv should hold one run, found runs {sorted(runs['run_id'])}")
    if runs.empty:
        found = "no run (header only)"
    else:
        found = f"{runs['method'].iloc[0]} run {int(runs['run_id'].iloc[0])}"
    expected = "no run (header only)" if label == NO_MODEL else label
    if found != expected:
        raise ValueError(f"competency.csv was corrected by '{label}' but bias_model.csv is {found}: "
                         "download all three files again, one after the other")


# ---------------------------------------------------------------------------
# Text the notebook prints
# ---------------------------------------------------------------------------

def describe_rho(label: str, result: RhoResult | None, df: pd.DataFrame, score: str = "task_score") -> str:
    n_workers, n_pairs = (result.n_workers, result.n_pairs) if result else sample_size(df, score)
    counts = f"n workers = {n_workers}, n pairs = {n_pairs}"
    if result is None:
        if n_workers < MIN_WORKERS or n_pairs < MIN_PAIRS:
            why = f"needs at least {MIN_WORKERS} workers and {MIN_PAIRS} tested pairs"
        else:
            why = "rho is undefined, one of the columns is constant"
        return f"{label}: not reported ({why}); {counts}"
    text = (f"{label}: rho = {result.rho:.3f}, 95% cluster-bootstrap CI "
            f"[{result.ci_low:.3f}, {result.ci_high:.3f}]; {counts}; "
            f"resamples {result.n_boot}, dropped {result.n_dropped}")
    if result.n_dropped > DROPPED_WARNING_SHARE * result.n_boot:
        text += (f" WARNING: more than {DROPPED_WARNING_SHARE:.0%} of resamples had an undefined rho; "
                 "the CI leaves them out and may be unreliable")
    return text


def summary(competency: pd.DataFrame, ratings: pd.DataFrame, n_boot: int = 10000,
            seed: int = DEFAULT_SEED) -> str:
    """Every pre-registered analysis, primary first, as lines of text."""
    model = bias_model(competency)
    corrected = ("UNCORRECTED: no bias model has run; equals task_score_raw" if model == NO_MODEL
                 else "bias-corrected")
    lines = [
        describe_rho(f"PRIMARY task_score ({corrected}) vs practical_test_score",
                     spearman_cluster_ci(competency, n_boot, seed), competency),
        describe_rho("SECONDARY task_score_raw (uncorrected) vs practical_test_score",
                     spearman_cluster_ci(competency, n_boot, seed, score="task_score_raw"),
                     competency, "task_score_raw"),
        describe_rho("SECONDARY n_eff >= 3 subset, task_score vs practical_test_score",
                     rho_where_strong(competency, n_boot, seed), competency.loc[strong(competency)]),
        describe_rho("SECONDARY task-stratified (ranks centred within task), task_score vs "
                     "practical_test_score",
                     stratified_spearman_cluster_ci(competency, n_boot, seed), competency),
    ]
    missing = tested_without_evidence(competency)
    lines.append(f"tested pairs with no submitted evidence: {missing.n_no_submitted_evidence} of "
                 f"{missing.n_tested} tested (no task_score, so not in the primary analysis)")
    lines.append(f"tested pairs with submitted but no counted evidence: {missing.n_submitted_not_counted} of "
                 f"{missing.n_tested} tested (they score the prior 0.5 and are in the primary analysis)")
    kappa = weighted_kappa(ratings)
    decisions = decision_agreement(ratings)
    if kappa is None:
        lines.append(f"weighted kappa: not reported (needs {MIN_ITEMS} items both raters approved, "
                     f"and ratings that are not all one value); n items = "
                     f"{len(_first_two(ratings, rated_only=True))}")
    else:
        lines.append(f"weighted kappa (quadratic, fixed 1-5 scale): kappa = {kappa.kappa:.3f}; "
                     f"n items = {kappa.n_items}; exact agreement {kappa.exact_agreement:.3f} "
                     "(descriptive, no interval)")
    share = "not reported" if decisions.agreement is None else f"{decisions.agreement:.3f}"
    lines.append(f"decision agreement: {decisions.n_agree} of {decisions.n_items} co-rated items "
                 f"({share}); {decisions.left_out_of_kappa} co-rated items are not in kappa "
                 "(descriptive, no interval)")
    lines.append(f"bias model: {model}")
    return "\n".join(lines)
