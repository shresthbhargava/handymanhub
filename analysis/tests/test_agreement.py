"""Inter-rater agreement: quadratic-weighted κ on ratings, and agreement on decisions."""
import numpy as np
import pandas as pd
import pytest

import phase2

T0 = pd.Timestamp("2027-01-04T09:00:00Z")


def ratings(rows):
    """rows: (item, mentor, decision, rating or None, minutes after T0, superseded)."""
    return pd.DataFrame([{
        "evidence_pid": f"e{item}", "worker_pid": "w", "task_code": "T", "capture_mode": "SELF",
        "mentor_pid": mentor, "assignment_reason": "PRIMARY", "decision": decision,
        "rating": np.nan if rating is None else float(rating), "confidence": 4.0,
        "assessed_at": T0 + pd.Timedelta(minutes=minute), "superseded": superseded,
    } for item, mentor, decision, rating, minute, superseded in rows], columns=phase2.RATINGS_COLUMNS)


def pairs(first, second):
    """Both raters approve every item; first[i] and second[i] are item i's ratings."""
    rows = []
    for i, (a, b) in enumerate(zip(first, second)):
        rows.append((i, "m1", "APPROVED", a, 2 * i, False))
        rows.append((i, "m2", "APPROVED", b, 2 * i + 1, False))
    return ratings(rows)


def moment_kappa(x, y):
    """Quadratic-weighted κ by its closed form, an independent check:
    2·cov(x, y) / (var x + var y + (mean x − mean y)²), population moments."""
    x, y = np.asarray(x, float), np.asarray(y, float)
    cov = ((x - x.mean()) * (y - y.mean())).mean()
    return 2 * cov / (x.var() + y.var() + (x.mean() - y.mean()) ** 2)


def test_perfect_agreement_on_varied_ratings_is_one():
    values = [1, 2, 3, 4, 5] * 10
    result = phase2.weighted_kappa(pairs(values, values))
    assert result.n_items == 50
    assert result.kappa == pytest.approx(1, abs=1e-12)
    assert result.exact_agreement == 1


def test_independent_random_ratings_are_near_zero():
    # 5000 items. The SE of quadratic κ under independence is about 1/√n = 0.014;
    # the tolerance, 0.05, is more than 3.5 SE.
    rng = np.random.default_rng(31)
    a, b = rng.integers(1, 6, 5000), rng.integers(1, 6, 5000)
    result = phase2.weighted_kappa(pairs(a, b))
    assert abs(result.kappa) < 0.05


def test_kappa_equals_its_closed_form_on_correlated_ratings():
    rng = np.random.default_rng(32)
    latent = rng.normal(size=400)
    a = np.clip(np.rint(3 + latent + rng.normal(0, 0.6, 400)), 1, 5)
    b = np.clip(np.rint(3.4 + latent + rng.normal(0, 0.6, 400)), 1, 5)  # b is more lenient
    assert phase2.weighted_kappa(pairs(a, b)).kappa == pytest.approx(moment_kappa(a, b), abs=1e-12)


def test_the_matrix_is_the_fixed_five_categories_not_the_ones_seen():
    # Only 1, 2 and 5 are used, and the disagreements are 1-vs-2 and 2-vs-5.
    # Squeezing the seen categories into 0, 1, 2 would make 2-vs-5 a one-step
    # disagreement like 1-vs-2 and raise κ; on the fixed 1-5 scale it is three steps.
    a = [1] * 10 + [2] * 10 + [5] * 10 + [1] * 5 + [2] * 5
    b = [1] * 10 + [2] * 10 + [5] * 10 + [2] * 5 + [5] * 5
    expected = moment_kappa(a, b)
    squeezed = moment_kappa(np.searchsorted([1, 2, 5], a), np.searchsorted([1, 2, 5], b))
    assert abs(expected - squeezed) > 0.02  # the check has teeth
    assert phase2.weighted_kappa(pairs(a, b)).kappa == pytest.approx(expected, abs=1e-12)


def test_fewer_than_ten_items_give_no_kappa():
    values = [1, 2, 3, 4, 5, 1, 2, 3, 4]
    assert phase2.weighted_kappa(pairs(values, values)) is None
    assert phase2.weighted_kappa(pairs(values + [5], values + [5])) is not None
    assert phase2.weighted_kappa(ratings([])) is None


def test_all_identical_ratings_give_no_kappa():
    # Expected agreement is 1, so κ is 0/0.
    assert phase2.weighted_kappa(pairs([4] * 30, [4] * 30)) is None


def test_one_constant_rater_gives_zero_not_none():
    # Expected agreement is below 1, so κ is defined; a constant rater carries no information.
    result = phase2.weighted_kappa(pairs([3] * 20, [1, 2, 3, 4, 5] * 4))
    assert result.kappa == pytest.approx(0, abs=1e-12)


def test_kappa_takes_the_first_two_current_ratings_in_time_order():
    rows = []
    for i in range(12):
        v = 1 + i % 5
        rows += [
            (i, "m3", "APPROVED", 1 if v != 1 else 5, 30, False),  # a third rater, later: ignored
            (i, "m2", "APPROVED", v, 20, False),                   # second in time, listed first
            (i, "m1", "APPROVED", 5 if v != 5 else 1, 5, True),    # replaced: ignored
            (i, "m1", "APPROVED", v, 10, False),                   # m1's current rating, first in time
            (i, "m4", "REJECTED", None, 1, False),                 # no rating: not a rated row
        ]
    result = phase2.weighted_kappa(ratings(rows))
    assert result.n_items == 12
    assert result.kappa == pytest.approx(1, abs=1e-12)


def test_an_item_with_one_current_rating_is_not_co_rated():
    rows = [(i, "m1", "APPROVED", 1 + i % 5, 0, False) for i in range(20)]
    rows += [(i, "m2", "APPROVED", 1 + i % 5, 5, True) for i in range(20)]  # all superseded
    assert phase2.weighted_kappa(ratings(rows)) is None


def test_decision_agreement_counts_the_first_two_decisions():
    rows = [
        (0, "m1", "APPROVED", 4, 0, False), (0, "m2", "APPROVED", 3, 1, False),      # agree, in κ
        (1, "m1", "APPROVED", 4, 0, False), (1, "m2", "REJECTED", None, 1, False),   # disagree
        (2, "m1", "NEEDS_MORE", None, 0, False), (2, "m2", "NEEDS_MORE", None, 1, False),  # agree
        (3, "m1", "APPROVED", 4, 0, False),                                          # one rater
        (4, "m1", "REJECTED", None, 0, True), (4, "m1", "APPROVED", 2, 2, False),
        (4, "m2", "APPROVED", 2, 3, False),                                          # agree, in κ
        (5, "m1", "REJECTED", None, 0, False), (5, "m2", "APPROVED", 5, 1, False),
        (5, "m3", "APPROVED", 5, 2, False),          # first two disagree; κ still uses m2 and m3
    ]
    result = phase2.decision_agreement(ratings(rows))
    assert result.n_items == 5
    assert result.n_agree == 3
    assert result.left_out_of_kappa == 2  # items 1 and 2: κ only has 0, 4 and 5
    assert result.table.loc["APPROVED", "REJECTED"] == 1
    assert result.table.loc["REJECTED", "APPROVED"] == 1
    assert result.table.loc["NEEDS_MORE", "NEEDS_MORE"] == 1
    assert result.table.loc["APPROVED", "APPROVED"] == 2
    assert list(result.table.index) == list(phase2.DECISIONS)
    assert result.agreement is None  # under 10 items: counts only, no proportion


def test_decision_agreement_gives_a_proportion_from_ten_items():
    rows = []
    for i in range(10):
        rows += [(i, "m1", "APPROVED", 3, 0, False),
                 (i, "m2", "APPROVED" if i < 7 else "NEEDS_MORE", 3 if i < 7 else None, 1, False)]
    result = phase2.decision_agreement(ratings(rows))
    assert result.n_items == 10
    assert result.agreement == pytest.approx(0.7)
    assert result.left_out_of_kappa == 3
