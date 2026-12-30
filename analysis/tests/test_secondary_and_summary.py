"""The pre-declared secondary analyses and the text summary the notebook prints."""
import io

import numpy as np
import pandas as pd
import pytest

import phase2
import synthetic


def load(**kwargs):
    pilot = synthetic.generate(**kwargs)
    return (phase2.load_competency(io.StringIO(pilot.competency_csv)),
            phase2.load_ratings(io.StringIO(pilot.ratings_csv)))


def test_the_strength_subset_keeps_only_n_eff_of_three_or_more():
    competency, _ = load(n_workers=60, n_tasks=6, seed=41)
    strong = competency["n_eff"] >= 3
    assert strong.any() and (~strong).any()
    result = phase2.rho_where_strong(competency, n_boot=200, seed=1)
    assert result == phase2.spearman_cluster_ci(competency[strong], n_boot=200, seed=1)


def test_the_strength_threshold_matches_the_vci_tolerance():
    # The VCI shows a level from n_eff >= 3 − 1e-9; the export writes 6 decimals.
    df = pd.DataFrame({"n_eff": [2.999999, 3.0, 3.000001]})
    assert list(phase2.strong(df)) == [False, True, True]


def test_tested_pairs_without_evidence_are_two_counts():
    competency, _ = load(n_workers=50, n_tasks=4, seed=42, p_tested=0.6, p_uncounted=0.3, p_no_evidence=0.2)
    result = phase2.tested_without_evidence(competency)
    tested = competency["practical_test_score"].notna()
    no_evidence = tested & competency["task_score"].isna()
    not_counted = tested & (competency["counted_evidence"] == 0) & competency["task_score"].notna()
    assert result.n_tested == tested.sum()
    assert result.n_no_submitted_evidence == no_evidence.sum()
    assert result.n_submitted_not_counted == not_counted.sum()
    assert 0 < result.n_no_submitted_evidence < result.n_tested
    assert 0 < result.n_submitted_not_counted < result.n_tested
    # The rows without evidence have no score, so the primary analysis leaves them out.
    assert phase2.sample_size(competency)[1] == result.n_tested - result.n_no_submitted_evidence


def test_the_summary_prints_both_counts():
    competency, ratings = load(n_workers=30, n_tasks=4, seed=48, p_tested=0.7, p_uncounted=0.2,
                               p_no_evidence=0.2)
    counts = phase2.tested_without_evidence(competency)
    lines = phase2.summary(competency, ratings, n_boot=100, seed=1).splitlines()
    assert (f"tested pairs with no submitted evidence: {counts.n_no_submitted_evidence} of "
            f"{counts.n_tested} tested") in lines[4]
    assert "not in the primary analysis" in lines[4]
    assert (f"tested pairs with submitted but no counted evidence: {counts.n_submitted_not_counted} of "
            f"{counts.n_tested} tested") in lines[5]
    assert "they score the prior 0.5 and are in the primary analysis" in lines[5]


def test_the_file_must_name_one_bias_model():
    competency, _ = load(n_workers=6, n_tasks=2, seed=43)
    assert phase2.bias_model(competency) == "synthetic run 1"
    mixed = competency.copy()
    mixed.loc[mixed.index[0], "bias_model"] = "dev-shrink-1 run 2"
    with pytest.raises(ValueError, match="one bias model"):
        phase2.bias_model(mixed)


def test_the_summary_runs_every_analysis_and_always_prints_n():
    competency, ratings = load(n_workers=40, n_tasks=6, seed=44, p_tested=0.8, p_uncounted=0.1)
    text = phase2.summary(competency, ratings, n_boot=300, seed=1)
    primary = phase2.spearman_cluster_ci(competency, n_boot=300, seed=1)
    lines = text.splitlines()
    assert lines[0].startswith("PRIMARY")
    assert f"rho = {primary.rho:.3f}" in lines[0]
    assert f"[{primary.ci_low:.3f}, {primary.ci_high:.3f}]" in lines[0]
    assert f"n workers = {primary.n_workers}, n pairs = {primary.n_pairs}" in lines[0]
    for label in ("SECONDARY task_score_raw", "SECONDARY n_eff >= 3", "tested pairs with no submitted",
                  "tested pairs with submitted but no counted", "weighted kappa", "decision agreement",
                  "bias model: synthetic run 1"):
        assert label in text, label
    assert "SECONDARY task-stratified" in text
    assert text.count("n workers =") == 4  # each ρ line names its n


def test_a_small_pilot_gets_no_number_but_still_its_n():
    competency, ratings = load(n_workers=4, n_tasks=3, seed=45, p_second_rater=0.1)
    text = phase2.summary(competency, ratings, n_boot=100, seed=1)
    first = text.splitlines()[0]
    assert "not reported" in first
    assert "n workers = 4, n pairs = 12" in first
    assert "rho =" not in text
    assert "kappa: not reported" in text


def test_many_dropped_resamples_are_flagged():
    df = pd.DataFrame({"worker_pid": ["a", "a", "a"] + list("bbccddee"),
                       "task_score": [0.1, 0.9, 0.3] + [0.5] * 8,
                       "practical_test_score": [10, 90, 40] + [50] * 8})
    result = phase2.spearman_cluster_ci(df, n_boot=500, seed=2)
    assert "WARNING" in phase2.describe_rho("PRIMARY", result, df)
    clean = phase2.spearman_cluster_ci(load(n_workers=30, n_tasks=4, seed=46)[0], n_boot=200, seed=2)
    assert clean.n_dropped == 0
    assert "WARNING" not in phase2.describe_rho("PRIMARY", clean, df)


def test_without_a_bias_model_the_primary_line_says_it_is_uncorrected():
    competency, ratings = load(n_workers=12, n_tasks=3, seed=47)
    competency = competency.assign(bias_model="none", task_score=competency["task_score_raw"])
    first = phase2.summary(competency, ratings, n_boot=100, seed=1).splitlines()[0]
    assert first.startswith("PRIMARY task_score (UNCORRECTED: no bias model has run; "
                            "equals task_score_raw)")
    assert "bias-corrected" not in first


def test_with_a_bias_model_the_primary_line_says_corrected():
    competency, ratings = load(n_workers=12, n_tasks=3, seed=47)
    first = phase2.summary(competency, ratings, n_boot=100, seed=1).splitlines()[0]
    assert first.startswith("PRIMARY task_score (bias-corrected)")
    assert "UNCORRECTED" not in first


def test_header_only_exports_give_a_summary_not_a_crash():
    competency = phase2.load_competency(io.StringIO(",".join(phase2.COMPETENCY_COLUMNS) + "\r\n"))
    ratings = phase2.load_ratings(io.StringIO(",".join(phase2.RATINGS_COLUMNS) + "\r\n"))
    text = phase2.summary(competency, ratings, n_boot=100, seed=1)
    assert "bias model: (no rows)" in text
    assert "n workers = 0, n pairs = 0" in text.splitlines()[0]
    assert "rho =" not in text


def test_kappa_and_decision_agreement_say_they_are_descriptive():
    competency, ratings = load(n_workers=40, n_tasks=6, seed=44)
    lines = phase2.summary(competency, ratings, n_boot=100, seed=1).splitlines()
    kappa = next(line for line in lines if line.startswith("weighted kappa"))
    decisions = next(line for line in lines if line.startswith("decision agreement"))
    assert "descriptive, no interval" in kappa
    assert "descriptive, no interval" in decisions


def test_the_dropped_resample_warning_says_unreliable():
    df = pd.DataFrame({"worker_pid": ["a", "a", "a"] + list("bbccddee"),
                       "task_score": [0.1, 0.9, 0.3] + [0.5] * 8,
                       "practical_test_score": [10, 90, 40] + [50] * 8})
    text = phase2.describe_rho("PRIMARY", phase2.spearman_cluster_ci(df, n_boot=500, seed=2), df)
    assert "may be unreliable" in text
    assert "too narrow" not in text
