"""The synthetic exports: right columns, reproducible, and the correlation they claim."""
import io
import math

import numpy as np
import pytest
from scipy import stats

import phase2
import synthetic


def load(pilot):
    return (phase2.load_competency(io.StringIO(pilot.competency_csv)),
            phase2.load_ratings(io.StringIO(pilot.ratings_csv)))


def test_the_files_load_with_the_real_loaders():
    pilot = synthetic.generate(n_workers=12, n_tasks=4, seed=1, p_tested=0.5, p_uncounted=0.2)
    competency, ratings = load(pilot)
    assert len(competency) == 12 * 4
    assert competency["worker_pid"].nunique() == 12
    assert competency["worker_pid"].str.fullmatch(r"[0-9a-f]{16}").all()
    assert competency["practical_test_score"].isna().any()
    assert competency["practical_test_score"].dropna().between(0, 100).all()
    uncounted = competency["counted_evidence"] == 0
    assert uncounted.any()
    assert (competency.loc[uncounted, "task_score"] == 0.5).all()
    assert (competency.loc[uncounted, "n_eff"] == 0).all()
    assert set(ratings["worker_pid"]) <= set(competency["worker_pid"])
    assert set(ratings["decision"]) <= {"APPROVED", "REJECTED", "NEEDS_MORE"}
    # rating is present exactly when the decision is APPROVED, as in the export.
    assert (ratings["rating"].notna() == (ratings["decision"] == "APPROVED")).all()
    assert ratings["rating"].dropna().between(1, 5).all()
    assert ratings["superseded"].any()


def test_tested_pairs_without_evidence_have_a_row_without_a_score():
    pilot = synthetic.generate(n_workers=40, n_tasks=5, seed=2, p_tested=0.6, p_uncounted=0.2, p_no_evidence=0.3)
    competency, ratings = load(pilot)
    no_evidence = competency["task_score"].isna()
    assert no_evidence.any()
    rows = competency.loc[no_evidence]
    assert rows["practical_test_score"].notna().all()  # untested pairs without evidence have no row
    assert rows[["task_score_raw", "bias_model", "n_eff"]].isna().all(axis=None)
    assert (rows["counted_evidence"] == 0).all()
    assert len(competency) < 40 * 5
    # And the other kind: submitted evidence, none of it counted, scoring the prior.
    uncounted = (competency["counted_evidence"] == 0) & competency["task_score"].notna()
    assert uncounted.any() and (competency.loc[uncounted, "task_score"] == 0.5).all()
    # A pair without evidence has no ratings.
    pairs = set(zip(rows["worker_pid"], rows["task_code"]))
    assert not pairs & set(zip(ratings["worker_pid"], ratings["task_code"]))
    # The rows stay in the export's order.
    keys = list(zip(competency["worker_pid"], competency["trade_code"], competency["task_code"]))
    assert keys == sorted(keys)


def test_the_bias_model_file_is_the_run_competency_names():
    pilot = synthetic.generate(n_workers=20, n_tasks=4, seed=3)
    competency, ratings = load(pilot)
    model = phase2.load_bias_model(io.StringIO(pilot.bias_model_csv))
    phase2.check_same_run(competency, model)
    assert set(model["mentor_pid"]) <= set(ratings["mentor_pid"])
    assert list(model["mentor_pid"]) == sorted(model["mentor_pid"])
    assert (model["n"] > 0).all()
    assert (model["shrunk"].abs() <= model["leniency"].abs()).all()


def test_same_seed_same_files_other_seed_other_files():
    a = synthetic.generate(seed=7)
    assert a == synthetic.generate(seed=7)
    assert a.competency_csv != synthetic.generate(seed=8).competency_csv


def test_true_spearman_is_the_bivariate_normal_formula():
    assert synthetic.true_spearman(0) == 0
    assert synthetic.true_spearman(1) == pytest.approx(1)
    assert synthetic.true_spearman(0.5) == pytest.approx(6 / math.pi * math.asin(0.25))


def test_the_population_correlation_is_the_one_claimed():
    # 30 000 pairs. The iid standard error of Spearman ρ near 0.48 is about
    # 1.06·(1 − ρ²)/√n ≈ 0.005; clustering by worker (10 pairs each, icc 0.5)
    # at most multiplies the variance by 1 + 9·0.5 = 5.5, so SE ≤ 0.012.
    # The tolerance, 0.04, is more than 3 of those standard errors.
    pilot = synthetic.generate(n_workers=3000, n_tasks=10, q=0.5, icc=0.5, seed=11)
    competency, _ = load(pilot)
    rho = stats.spearmanr(competency["task_score"], competency["practical_test_score"]).statistic
    assert rho == pytest.approx(pilot.true_rho, abs=0.04)
    raw = stats.spearmanr(competency["task_score_raw"], competency["practical_test_score"]).statistic
    assert raw < rho  # mentor leniency is noise the corrected score does not carry


def test_a_null_world_has_no_correlation():
    # Same bound as above, around ρ = 0: SE ≤ 1.06·√5.5/√30000 ≈ 0.014.
    pilot = synthetic.generate(n_workers=3000, n_tasks=10, q=0.0, icc=0.5, seed=12)
    competency, _ = load(pilot)
    rho = stats.spearmanr(competency["task_score"], competency["practical_test_score"]).statistic
    assert pilot.true_rho == 0
    assert abs(rho) < 0.05
