"""Task-stratified ρ: ranks centred within each task, so differences between tasks drop out."""
import io

import numpy as np
import pandas as pd
import pytest
from scipy import stats

import phase2
import synthetic


def task_effects_only(n_workers=300, n_tasks=8, seed=61):
    """Both scores follow the task's difficulty and nothing else about the worker."""
    rng = np.random.default_rng(seed)
    effect = rng.normal(0, 2, n_tasks)
    w, t = np.meshgrid(np.arange(n_workers), np.arange(n_tasks), indexing="ij")
    w, t = w.ravel(), t.ravel()
    return pd.DataFrame({
        "worker_pid": [f"w{i:04d}" for i in w], "trade_code": "SYN",
        "task_code": [f"T{i:02d}" for i in t],
        "task_score": effect[t] + rng.normal(0, 1, len(w)),
        "practical_test_score": effect[t] + rng.normal(0, 1, len(w)),
    })


def test_task_effects_alone_give_a_pooled_rho_but_no_stratified_rho():
    # 2400 pairs; within a task the two scores are independent, and nothing is
    # clustered by worker, so the SE of the stratified ρ is about 1/√2400 = 0.02.
    # The tolerance, 0.08, is 4 SE. The pooled ρ is about 0.75 here.
    df = task_effects_only()
    pooled = phase2.spearman_cluster_ci(df, n_boot=500, seed=1)
    stratified = phase2.stratified_spearman_cluster_ci(df, n_boot=500, seed=1)
    assert pooled.rho > 0.5
    assert pooled.ci_low > 0
    assert abs(stratified.rho) < 0.08
    assert stratified.ci_low < 0 < stratified.ci_high
    assert (stratified.n_workers, stratified.n_pairs) == (300, 2400)


def test_real_within_task_signal_shows_in_both():
    # synthetic.py has no task effects, so both estimate the true ρ, 0.48.
    # Same data and SE bound as the primary's large-data test: tolerance 0.08.
    pilot = synthetic.generate(n_workers=600, n_tasks=8, q=0.5, icc=0.5, seed=21)
    df = phase2.load_competency(io.StringIO(pilot.competency_csv))
    pooled = phase2.spearman_cluster_ci(df, n_boot=500, seed=1)
    stratified = phase2.stratified_spearman_cluster_ci(df, n_boot=500, seed=1)
    for result in (pooled, stratified):
        assert result.rho == pytest.approx(pilot.true_rho, abs=0.08)
        assert result.ci_low > 0


def test_with_one_task_it_is_the_pooled_rho():
    # Ranks scaled and centred within a single task are an affine map of the
    # pooled ranks, and the resamples are drawn identically, so all of it matches.
    df = task_effects_only(n_workers=40, n_tasks=1, seed=62)
    stratified = phase2.stratified_spearman_cluster_ci(df, n_boot=300, seed=3)
    pooled = phase2.spearman_cluster_ci(df, n_boot=300, seed=3)
    assert (stratified.n_workers, stratified.n_pairs, stratified.n_dropped) == \
        (pooled.n_workers, pooled.n_pairs, pooled.n_dropped)
    for field in ("rho", "ci_low", "ci_high"):  # equal up to floating-point rounding
        assert getattr(stratified, field) == pytest.approx(getattr(pooled, field), abs=1e-12)


def test_ranks_are_centred_within_each_task_with_ties_averaged():
    values = np.array([3.0, 1.0, 1.0, 10.0, 20.0, 5.0])
    tasks = np.array([0, 0, 0, 1, 1, 2])
    # Task 0: ranks 3, 1.5, 1.5 of 3, mean 2, divided by 3. Task 1: 1, 2 of 2.
    # Task 2 has one pair, which carries no within-task information: 0.
    expected = [1 / 3, -1 / 6, -1 / 6, -0.25, 0.25, 0.0]
    assert phase2._centred_task_ranks(values, tasks) == pytest.approx(expected)


def test_same_minimums_and_undefined_cases_as_the_primary():
    four = task_effects_only(n_workers=4, n_tasks=5, seed=63)
    assert phase2.stratified_spearman_cluster_ci(four, n_boot=100, seed=1) is None
    # Ten workers, each tested on their own task: no task has two pairs.
    alone = task_effects_only(n_workers=10, n_tasks=1, seed=64).assign(
        task_code=[f"T{i}" for i in range(10)])
    assert phase2.stratified_spearman_cluster_ci(alone, n_boot=100, seed=1) is None


def test_the_summary_reports_it_with_its_n():
    pilot = synthetic.generate(n_workers=30, n_tasks=5, seed=65)
    competency = phase2.load_competency(io.StringIO(pilot.competency_csv))
    ratings = phase2.load_ratings(io.StringIO(pilot.ratings_csv))
    text = phase2.summary(competency, ratings, n_boot=100, seed=1)
    line = next(l for l in text.splitlines() if l.startswith("SECONDARY task-stratified"))
    assert "n workers = 30, n pairs = 150" in line


def test_it_is_the_mean_of_per_task_rho_weighted_by_n_squared_minus_one_over_n():
    # The estimand: with no ties, centred ranks of a task of n_t pairs have sum of
    # squares (n_t² − 1)/(12·n_t) in both columns, so the stratified ρ is the mean
    # of the per-task Spearman ρ weighted by (n_t² − 1)/n_t: about n_t, so each pair
    # counts about equally. Tasks of 200, 20 and 60 pairs with ρ_t near 0.79, −0.74
    # and 0.09 (seed 1992) give 0.526. Without the division by n_t the weights would
    # be n_t(n_t² − 1), and the large task would dominate: 0.759.
    rng = np.random.default_rng(1992)
    sizes, targets = (200, 20, 60), (0.79, -0.74, 0.09)
    columns = []
    for task, (n, r) in enumerate(zip(sizes, targets)):
        x = rng.standard_normal(n)
        columns.append((x, r * x + np.sqrt(1 - r * r) * rng.standard_normal(n), np.full(n, task)))
    per_task = np.array([stats.spearmanr(x, y).statistic for x, y, _ in columns])
    assert per_task == pytest.approx(targets, abs=0.015)
    x, y, tasks = (np.concatenate(parts) for parts in zip(*columns))

    rho = phase2._stratified(x, y, tasks)

    weights = np.array([(n * n - 1) / n for n in sizes])
    assert rho == pytest.approx(weights @ per_task / weights.sum(), abs=1e-12)
    assert rho == pytest.approx(0.526, abs=5e-4)
    cubic = np.array([n * (n * n - 1) for n in sizes])
    assert cubic @ per_task / cubic.sum() == pytest.approx(0.759, abs=5e-4)
    assert abs(rho - per_task.mean()) > 0.4  # not the plain mean of the three either
