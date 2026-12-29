"""spearman_cluster_ci: ρ over (worker, task) pairs, CI from resampling workers."""
import dataclasses
import io

import numpy as np
import pandas as pd
import pytest

import phase2
import synthetic


def competency(**kwargs):
    return phase2.load_competency(io.StringIO(synthetic.generate(**kwargs).competency_csv))


def frame(workers, scores, tests):
    return pd.DataFrame({"worker_pid": workers, "task_score": scores,
                         "practical_test_score": tests})


def test_large_data_lands_on_the_known_value_and_the_ci_covers_it():
    # 600 workers × 8 tasks. SE of ρ ≤ 1.06·(1 − 0.48²)·√(1 + 7·0.5)/√4800 ≈ 0.025
    # (iid SE times the largest design effect icc 0.5 can give). Tolerance 0.08 > 3 SE.
    pilot = synthetic.generate(n_workers=600, n_tasks=8, q=0.5, icc=0.5, seed=21)
    df = phase2.load_competency(io.StringIO(pilot.competency_csv))
    result = phase2.spearman_cluster_ci(df, n_boot=2000, seed=5)
    assert result.n_workers == 600
    assert result.n_pairs == 4800
    assert result.n_dropped == 0
    assert result.rho == pytest.approx(pilot.true_rho, abs=0.08)
    assert result.ci_low < pilot.true_rho < result.ci_high
    assert result.ci_low < result.rho < result.ci_high
    # The interval is neither degenerate nor absurdly wide at this n.
    assert 0.02 < result.ci_high - result.ci_low < 0.2


def test_the_cluster_ci_keeps_its_coverage_when_workers_are_strongly_clustered():
    # 200 pilots of 25 workers × 8 tasks, icc 0.8: most of the variation is
    # between workers. A bootstrap that resampled pairs would treat 200 pairs
    # as independent; this one must reach near-nominal coverage of the true ρ.
    # Monte Carlo SE of a coverage near 0.95 over 200 pilots is about 0.015;
    # the bounds allow 0.85 to 0.995 (percentile intervals at n = 25 clusters
    # run a little narrow, so the lower bound leaves room for that, not more).
    true_rho = synthetic.true_spearman(0.5)
    covered = 0
    for rep in range(200):
        df = competency(n_workers=25, n_tasks=8, q=0.5, icc=0.8, seed=1000 + rep)
        result = phase2.spearman_cluster_ci(df, n_boot=400, seed=rep)
        covered += result.ci_low <= true_rho <= result.ci_high
    assert 0.85 <= covered / 200 <= 0.995


def test_only_rows_with_both_scores_are_pairs():
    df = competency(n_workers=40, n_tasks=5, seed=3, p_tested=0.5)
    tested = df["practical_test_score"].notna()
    result = phase2.spearman_cluster_ci(df, n_boot=200, seed=1)
    assert result.n_pairs == tested.sum()
    assert result.n_workers == df.loc[tested, "worker_pid"].nunique()
    alone = phase2.spearman_cluster_ci(df[tested], n_boot=200, seed=1)
    assert alone == result


def test_the_score_column_can_be_the_raw_score():
    df = competency(n_workers=40, n_tasks=5, seed=4)
    raw = phase2.spearman_cluster_ci(df, n_boot=200, seed=1, score="task_score_raw")
    swapped = df.assign(task_score=df["task_score_raw"])
    assert raw.score == "task_score_raw"
    assert dataclasses.replace(raw, score="task_score") == \
        phase2.spearman_cluster_ci(swapped, n_boot=200, seed=1)
    assert raw.rho != phase2.spearman_cluster_ci(df, n_boot=200, seed=1).rho


def test_the_same_seed_gives_the_same_interval():
    df = competency(n_workers=30, n_tasks=4, seed=5)
    assert phase2.spearman_cluster_ci(df, n_boot=300, seed=9) == \
        phase2.spearman_cluster_ci(df, n_boot=300, seed=9)


def test_below_five_workers_or_eight_pairs_there_is_no_number():
    four_workers = frame(np.repeat(["a", "b", "c", "d"], 5), np.arange(20) / 20, np.arange(20))
    assert phase2.spearman_cluster_ci(four_workers, n_boot=100, seed=1) is None
    seven_pairs = frame(["a", "b", "c", "d", "e", "a", "b"], np.arange(7) / 7, np.arange(7))
    assert phase2.spearman_cluster_ci(seven_pairs, n_boot=100, seed=1) is None
    eight_pairs = frame(["a", "b", "c", "d", "e", "a", "b", "c"], np.arange(8) / 8, np.arange(8))
    assert phase2.spearman_cluster_ci(eight_pairs, n_boot=100, seed=1) is not None


def test_untested_rows_do_not_count_towards_the_minimum():
    df = frame(np.repeat(list("abcde"), 2), np.arange(10) / 10,
               [1, 2, 3, 4, 5, 6, 7, np.nan, np.nan, np.nan])
    assert phase2.spearman_cluster_ci(df, n_boot=100, seed=1) is None


def test_no_number_when_rho_is_undefined_on_the_data_itself():
    df = frame(np.repeat(list("abcde"), 2), [0.5] * 10, np.arange(10))
    assert phase2.spearman_cluster_ci(df, n_boot=100, seed=1) is None


def test_resamples_where_rho_is_undefined_are_dropped_and_counted():
    # Worker a has varied pairs; b to e all score 0.5 and 50. A resample that
    # draws a no times has constant columns, so ρ is undefined there. That
    # happens with probability (4/5)^5 = 0.32768. With 4000 resamples the
    # binomial SE of the dropped share is 0.0074; tolerance 0.03 is 4 SE.
    df = frame(["a", "a", "a"] + list("bbccddee"),
               [0.1, 0.9, 0.3] + [0.5] * 8, [10, 90, 40] + [50] * 8)
    result = phase2.spearman_cluster_ci(df, n_boot=4000, seed=2)
    assert result.n_boot == 4000
    assert result.n_dropped / 4000 == pytest.approx(0.8 ** 5, abs=0.03)
    assert np.isfinite([result.ci_low, result.ci_high]).all()
