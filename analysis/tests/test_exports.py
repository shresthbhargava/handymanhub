"""Reading the three pilot exports exactly as PilotExportService writes them."""
import io
import pathlib
import re

import pandas as pd
import pytest

import phase2

JAVA = (pathlib.Path(__file__).resolve().parents[2]
        / "src/main/java/com/handymanhub/pilot/service/PilotExportService.java")


def java_headers():
    """The column lists of each `new Csv(...)` in the export service, in file order."""
    source = JAVA.read_text(encoding="utf-8")
    calls = re.findall(r"new Csv\((.*?)\);", source, flags=re.S)
    return [re.findall(r'"([^"]+)"', call) for call in calls]


def test_columns_match_the_java_export():
    competency, ratings, bias_model = java_headers()
    assert list(phase2.COMPETENCY_COLUMNS) == competency
    assert list(phase2.RATINGS_COLUMNS) == ratings
    assert list(phase2.BIAS_MODEL_COLUMNS) == bias_model


COMPETENCY_CSV = (
    "worker_pid,trade_code,task_code,difficulty,safety_critical,task_score,task_score_raw,bias_model,"
    "n_eff,counted_evidence,practical_test_score,practical_test_date,practical_test_list_version\r\n"
    "4b72bbcbe6a34994,ELEC,ELEC-EARTH,3,true,0.750003,0.781250,dev-shrink-1 run 7,"
    "3.000000,4,72,2026-12-20T10:15:30Z,1\r\n"
    "4b72bbcbe6a34994,ELEC,ELEC-MCB,2,false,0.500000,0.500000,dev-shrink-1 run 7,"
    "0.000000,0,,,\r\n"
)

RATINGS_CSV = (
    "evidence_pid,worker_pid,task_code,capture_mode,mentor_pid,assignment_reason,decision,rating,"
    "confidence,assessed_at,superseded\r\n"
    "0a1b2c3d4e5f6071,4b72bbcbe6a34994,ELEC-EARTH,SELF,aa00aa00aa00aa00,PRIMARY,APPROVED,4,5,"
    "2026-12-01T09:00:00.123456Z,false\r\n"
    "0a1b2c3d4e5f6071,4b72bbcbe6a34994,ELEC-EARTH,SELF,bb11bb11bb11bb11,SECOND_RATER,REJECTED,,3,"
    "2026-12-02T09:00:00Z,true\r\n"
)


def test_competency_cells_get_their_types():
    df = phase2.load_competency(io.StringIO(COMPETENCY_CSV))
    assert len(df) == 2
    first, second = df.iloc[0], df.iloc[1]
    assert first["worker_pid"] == "4b72bbcbe6a34994"
    assert first["difficulty"] == 3
    assert first["safety_critical"] is True or first["safety_critical"] == True  # noqa: E712
    assert second["safety_critical"] == False  # noqa: E712
    assert first["task_score"] == pytest.approx(0.750003)
    assert first["task_score_raw"] == pytest.approx(0.78125)
    assert first["practical_test_score"] == 72
    assert pd.isna(second["practical_test_score"])
    assert first["practical_test_date"] == pd.Timestamp("2026-12-20T10:15:30Z")
    assert pd.isna(second["practical_test_date"])
    assert first["practical_test_list_version"] == 1
    assert pd.isna(second["practical_test_list_version"])


def test_a_tested_row_without_a_list_version_is_refused():
    # A test recorded before the in-app list existed: which list it was is unknown.
    blank = COMPETENCY_CSV.replace("2026-12-20T10:15:30Z,1\r\n", "2026-12-20T10:15:30Z,\r\n", 1)
    with pytest.raises(ValueError, match="practical_test_list_version"):
        phase2.load_competency(io.StringIO(blank))


def test_a_list_version_on_an_untested_row_is_refused():
    stray = COMPETENCY_CSV.replace("0.000000,0,,,\r\n", "0.000000,0,,,1\r\n", 1)
    with pytest.raises(ValueError, match="practical_test_list_version"):
        phase2.load_competency(io.StringIO(stray))


@pytest.mark.parametrize("cell", ["0", "1.5", "x", "-1"])
def test_a_list_version_must_be_a_whole_number_from_one(cell):
    odd = COMPETENCY_CSV.replace("2026-12-20T10:15:30Z,1\r\n", f"2026-12-20T10:15:30Z,{cell}\r\n", 1)
    with pytest.raises(ValueError, match="practical_test_list_version"):
        phase2.load_competency(io.StringIO(odd))


# ELEC tested under list version 1 on two tasks and version 2 on two others; one
# task of each version has no submitted evidence. PLUMB only under version 1.
MIXED_CSV = (
    ",".join(phase2.COMPETENCY_COLUMNS) + "\r\n"
    "aaaaaaaaaaaaaaaa,ELEC,ELEC-A,1,false,0.600000,0.600000,dev-shrink-1 run 7,2.000000,2,70,2026-12-20T10:00:00Z,1\r\n"
    "aaaaaaaaaaaaaaaa,ELEC,ELEC-B,2,false,,,,,0,65,2026-12-20T10:00:00Z,1\r\n"
    "bbbbbbbbbbbbbbbb,ELEC,ELEC-C,3,true,0.700000,0.700000,dev-shrink-1 run 7,2.000000,2,80,2027-01-20T10:00:00Z,2\r\n"
    "bbbbbbbbbbbbbbbb,ELEC,ELEC-D,3,false,,,,,0,75,2027-01-20T10:00:00Z,2\r\n"
)


def test_mixed_list_versions_in_a_trade_are_refused_unless_the_newest_is_chosen():
    with pytest.raises(ValueError, match=r"ELEC.*\[1, 2\].*version="):
        phase2.load_competency(io.StringIO(MIXED_CSV))

    v2 = phase2.load_competency(io.StringIO(MIXED_CSV), version=2)
    tested = v2.loc[v2["practical_test_score"].notna()]
    assert list(tested["task_code"]) == ["ELEC-C", "ELEC-D"]
    assert set(tested["practical_test_list_version"]) == {2}
    # The version 1 row with evidence stays, untested; the one that was only a test goes.
    assert list(v2["task_code"]) == ["ELEC-A", "ELEC-C", "ELEC-D"]
    untested = v2.loc[v2["task_code"] == "ELEC-A"].iloc[0]
    assert pd.isna(untested["practical_test_score"])
    assert pd.isna(untested["practical_test_date"])
    assert pd.isna(untested["practical_test_list_version"])


# The export keeps only the latest test of a (worker, task): once a later version
# has tests, a pair tested again is no longer in the file under the earlier one.
@pytest.mark.parametrize("choice", [1, {"ELEC": 1}])
def test_an_older_version_than_the_file_holds_is_refused(choice):
    with pytest.raises(ValueError, match="tests for ELEC are under v2; a cohort's analysis file must be "
                                         "downloaded before the next version's first test"):
        phase2.load_competency(io.StringIO(MIXED_CSV), version=choice)


def test_a_chosen_version_must_be_one_each_tested_trade_has():
    with pytest.raises(ValueError, match="version 3"):
        phase2.load_competency(io.StringIO(MIXED_CSV), version=3)
    plumb = MIXED_CSV + ("cccccccccccccccc,PLUMB,PLUMB-A,1,false,,,,,0,50,2026-12-20T10:00:00Z,1\r\n")
    with pytest.raises(ValueError, match="version 2 in PLUMB"):
        phase2.load_competency(io.StringIO(plumb), version=2)


# ELEC's cohort of interest is version 2; PLUMB's, also tested twice, is version 1.
TWO_TRADES_CSV = MIXED_CSV + (
    "cccccccccccccccc,PLUMB,PLUMB-A,1,false,,,,,0,50,2026-12-20T10:00:00Z,1\r\n"
    "dddddddddddddddd,PLUMB,PLUMB-B,1,false,,,,,0,55,2027-01-20T10:00:00Z,3\r\n"
)


def tasks_tested(df):
    return list(df.loc[df["practical_test_score"].notna(), "task_code"])


def test_a_version_can_be_chosen_per_trade():
    df = phase2.load_competency(io.StringIO(TWO_TRADES_CSV), version={"ELEC": 2, "PLUMB": 3})
    assert tasks_tested(df) == ["ELEC-C", "ELEC-D", "PLUMB-B"]
    with pytest.raises(ValueError, match="tests for PLUMB are under v3"):
        phase2.load_competency(io.StringIO(TWO_TRADES_CSV), version={"ELEC": 2, "PLUMB": 1})


def test_a_trade_left_out_of_the_choice_must_have_only_one_version():
    with pytest.raises(ValueError, match=r"PLUMB.*\[1, 3\].*version="):
        phase2.load_competency(io.StringIO(TWO_TRADES_CSV), version={"ELEC": 2})
    one_plumb = MIXED_CSV + "cccccccccccccccc,PLUMB,PLUMB-A,1,false,,,,,0,50,2026-12-20T10:00:00Z,1\r\n"
    df = phase2.load_competency(io.StringIO(one_plumb), version={"ELEC": 2})
    assert tasks_tested(df) == ["ELEC-C", "ELEC-D", "PLUMB-A"]
    # An empty choice is no choice.
    with pytest.raises(ValueError, match=r"ELEC.*\[1, 2\]"):
        phase2.load_competency(io.StringIO(MIXED_CSV), version={})


@pytest.mark.parametrize("choice", [{"ELEC": 3}, {"ELEC": 2, "ELCE": 1}])
def test_a_choice_must_name_a_tested_trade_and_one_of_its_versions(choice):
    with pytest.raises(ValueError, match="no practical test under"):
        phase2.load_competency(io.StringIO(MIXED_CSV), version=choice)


def test_one_version_needs_no_choice_and_may_be_named():
    assert len(phase2.load_competency(io.StringIO(COMPETENCY_CSV))) == 2
    assert len(phase2.load_competency(io.StringIO(COMPETENCY_CSV), version=1)) == 2
    with pytest.raises(ValueError, match="version 2"):
        phase2.load_competency(io.StringIO(COMPETENCY_CSV), version=2)


def test_ratings_cells_get_their_types():
    df = phase2.load_ratings(io.StringIO(RATINGS_CSV))
    assert len(df) == 2
    assert df.iloc[0]["rating"] == 4
    assert pd.isna(df.iloc[1]["rating"])
    assert df.iloc[0]["superseded"] == False  # noqa: E712
    assert df.iloc[1]["superseded"] == True  # noqa: E712
    assert df.iloc[0]["assessed_at"] == pd.Timestamp("2026-12-01T09:00:00.123456Z")
    assert df.iloc[1]["decision"] == "REJECTED"


BIAS_MODEL_CSV = (
    "run_id,method,computed_at,items_used,mentor_pid,n,leniency,shrunk\r\n"
    "7,dev-shrink-1,2026-12-20T19:30:00.123456Z,12,aa00aa00aa00aa00,4,-0.7500,-0.3333\r\n"
    "7,dev-shrink-1,2026-12-20T19:30:00.123456Z,12,bb11bb11bb11bb11,1,2.0000,0.3333\r\n"
)


def test_bias_model_cells_get_their_types():
    df = phase2.load_bias_model(io.StringIO(BIAS_MODEL_CSV))
    assert len(df) == 2
    first = df.iloc[0]
    assert first["run_id"] == 7
    assert first["method"] == "dev-shrink-1"
    assert first["computed_at"] == pd.Timestamp("2026-12-20T19:30:00.123456Z")
    assert first["items_used"] == 12
    assert first["mentor_pid"] == "aa00aa00aa00aa00"
    assert first["n"] == 4
    assert first["leniency"] == pytest.approx(-0.75)
    assert first["shrunk"] == pytest.approx(-0.3333)


def test_a_run_with_no_mentors_is_one_row_with_empty_mentor_cells():
    df = phase2.load_bias_model(io.StringIO(
        "run_id,method,computed_at,items_used,mentor_pid,n,leniency,shrunk\r\n"
        "8,dev-shrink-1,2026-12-21T19:30:00Z,0,,,,\r\n"))
    assert len(df) == 1
    assert df.iloc[0]["run_id"] == 8
    assert df[["mentor_pid", "n", "leniency", "shrunk"]].isna().all(axis=None)


def test_a_bias_model_file_with_other_columns_is_refused():
    with pytest.raises(ValueError, match="shrunk"):
        phase2.load_bias_model(io.StringIO(BIAS_MODEL_CSV.replace("shrunk", "shrink", 1)))


def test_a_file_with_other_columns_is_refused():
    renamed = COMPETENCY_CSV.replace("task_score_raw", "raw_score", 1)
    with pytest.raises(ValueError, match="task_score_raw"):
        phase2.load_competency(io.StringIO(renamed))
    with pytest.raises(ValueError):
        phase2.load_ratings(io.StringIO(COMPETENCY_CSV))


def test_an_unknown_boolean_is_refused():
    broken = COMPETENCY_CSV.replace(",true,", ",yes,", 1)
    with pytest.raises(ValueError, match="safety_critical"):
        phase2.load_competency(io.StringIO(broken))


def test_an_unknown_decision_is_refused():
    broken = RATINGS_CSV.replace(",REJECTED,", ",MAYBE,", 1)
    with pytest.raises(ValueError, match="decision"):
        phase2.load_ratings(io.StringIO(broken))


@pytest.mark.parametrize("rating", ["0", "6", "3.5", "-1"])
def test_a_rating_outside_one_to_five_is_refused(rating):
    broken = RATINGS_CSV.replace(",APPROVED,4,", f",APPROVED,{rating},", 1)
    with pytest.raises(ValueError, match="rating"):
        phase2.load_ratings(io.StringIO(broken))


def test_a_blank_rating_is_allowed():
    df = phase2.load_ratings(io.StringIO(RATINGS_CSV))
    assert df["rating"].isna().sum() == 1


def touch(folder, *names):
    for name in names:
        (folder / name).write_text("", encoding="utf-8")


def test_the_downloaded_file_names_are_found(tmp_path):
    touch(tmp_path, "hunarsetu-competency-2027-03-16.csv", "hunarsetu-ratings-2027-03-16.csv",
          "hunarsetu-bias-model-2027-03-16.csv", "hunarsetu-ops-report-7d-2027-03-16.csv")
    assert phase2.find_exports(tmp_path) == (tmp_path / "hunarsetu-competency-2027-03-16.csv",
                                             tmp_path / "hunarsetu-ratings-2027-03-16.csv",
                                             tmp_path / "hunarsetu-bias-model-2027-03-16.csv")


def test_the_plain_names_are_found(tmp_path):
    touch(tmp_path, "competency.csv", "ratings.csv", "bias_model.csv")
    assert phase2.find_exports(tmp_path) == (tmp_path / "competency.csv", tmp_path / "ratings.csv",
                                             tmp_path / "bias_model.csv")


def test_no_exports_is_none(tmp_path):
    assert phase2.find_exports(tmp_path) is None
    assert phase2.find_exports(tmp_path / "missing") is None


def test_one_file_without_the_others_is_an_error(tmp_path):
    touch(tmp_path, "hunarsetu-competency-2027-03-16.csv")
    with pytest.raises(ValueError, match="ratings"):
        phase2.find_exports(tmp_path)
    touch(tmp_path, "hunarsetu-ratings-2027-03-16.csv")
    with pytest.raises(ValueError, match="bias"):
        phase2.find_exports(tmp_path)


def test_two_candidates_for_one_file_is_an_error(tmp_path):
    touch(tmp_path, "hunarsetu-competency-2027-03-16.csv", "hunarsetu-competency-2027-03-17.csv",
          "hunarsetu-ratings-2027-03-16.csv", "hunarsetu-bias-model-2027-03-16.csv")
    with pytest.raises(ValueError, match="2027-03-17"):
        phase2.find_exports(tmp_path)


@pytest.mark.parametrize("names", [
    ("hunarsetu-competency-2027-03-16.csv", "hunarsetu-ratings-2027-03-16.csv", "hunarsetu-bias-model-2027-03-17.csv"),
    ("hunarsetu-competency-2027-03-16.csv", "hunarsetu-ratings-2027-03-15.csv", "hunarsetu-bias-model-2027-03-16.csv"),
    ("hunarsetu-competency-2027-03-16.csv", "ratings.csv", "hunarsetu-bias-model-2027-03-16.csv"),
])
def test_the_three_files_must_carry_the_same_date(tmp_path, names):
    touch(tmp_path, *names)
    with pytest.raises(ValueError, match="same date"):
        phase2.find_exports(tmp_path)


def bias_model_file(run_id, method="dev-shrink-1", mentors=1):
    rows = "".join(f"{run_id},{method},2026-12-20T19:30:00Z,12,{i:016x},3,0.5000,0.1875\r\n"
                   for i in range(mentors))
    return phase2.load_bias_model(io.StringIO(",".join(phase2.BIAS_MODEL_COLUMNS) + "\r\n" + rows))


def competency_file(label):
    return phase2.load_competency(io.StringIO(COMPETENCY_CSV.replace("dev-shrink-1 run 7", label)))


def test_the_bias_model_file_must_be_the_run_competency_names():
    phase2.check_same_run(competency_file("dev-shrink-1 run 7"), bias_model_file(7))
    with pytest.raises(ValueError, match="run 8"):
        phase2.check_same_run(competency_file("dev-shrink-1 run 7"), bias_model_file(8))
    with pytest.raises(ValueError, match="other-method run 7"):
        phase2.check_same_run(competency_file("dev-shrink-1 run 7"), bias_model_file(7, "other-method"))


def test_a_run_with_no_mentors_still_names_its_run():
    empty_run = phase2.load_bias_model(io.StringIO(
        ",".join(phase2.BIAS_MODEL_COLUMNS) + "\r\n7,dev-shrink-1,2026-12-20T19:30:00Z,0,,,,\r\n"))
    phase2.check_same_run(competency_file("dev-shrink-1 run 7"), empty_run)


def test_no_model_means_a_header_only_bias_model_file():
    header_only = bias_model_file(7, mentors=0)
    phase2.check_same_run(competency_file("none"), header_only)
    with pytest.raises(ValueError, match="none"):
        phase2.check_same_run(competency_file("none"), bias_model_file(7))
    with pytest.raises(ValueError, match="no run"):
        phase2.check_same_run(competency_file("dev-shrink-1 run 7"), header_only)


def test_a_bias_model_file_of_two_runs_is_refused():
    two = pd.concat([bias_model_file(7), bias_model_file(8)], ignore_index=True)
    with pytest.raises(ValueError, match="one run"):
        phase2.check_same_run(competency_file("dev-shrink-1 run 7"), two)


def test_rows_without_evidence_name_no_model():
    # A tested pair with no submitted evidence has an empty bias_model; only scored rows name the run.
    unscored = COMPETENCY_CSV + "4b72bbcbe6a34994,ELEC,ELEC-RCD,2,true,,,,,0,61,2026-12-20T10:15:30Z,1\r\n"
    df = phase2.load_competency(io.StringIO(unscored))
    assert phase2.bias_model(df) == "dev-shrink-1 run 7"
    phase2.check_same_run(df, bias_model_file(7))
    only_unscored = phase2.load_competency(io.StringIO(
        ",".join(phase2.COMPETENCY_COLUMNS) + "\r\n"
        "4b72bbcbe6a34994,ELEC,ELEC-RCD,2,true,,,,,0,61,2026-12-20T10:15:30Z,1\r\n"))
    assert phase2.bias_model(only_unscored) == phase2.NO_ROWS


def test_load_exports_refuses_a_set_from_two_runs(tmp_path):
    names = ("competency.csv", "ratings.csv", "bias_model.csv")
    header = ",".join(phase2.BIAS_MODEL_COLUMNS) + "\r\n"
    for body in (header + "8,dev-shrink-1,2026-12-20T19:30:00Z,12,aa00aa00aa00aa00,3,0.5000,0.1875\r\n",
                 header + "7,dev-shrink-1,2026-12-20T19:30:00Z,12,aa00aa00aa00aa00,3,0.5000,0.1875\r\n"):
        for name, text in zip(names, (COMPETENCY_CSV, RATINGS_CSV, body)):
            (tmp_path / name).write_text(text, encoding="utf-8", newline="")
        paths = phase2.find_exports(tmp_path)
        if body.startswith(header + "8,"):
            with pytest.raises(ValueError, match="run 8"):
                phase2.load_exports(paths)
        else:
            competency, ratings, model = phase2.load_exports(paths)
            assert (len(competency), len(ratings), len(model)) == (2, 2, 1)


def test_load_exports_passes_the_chosen_version_on(tmp_path):
    header = ",".join(phase2.BIAS_MODEL_COLUMNS) + "\r\n"
    model = header + "7,dev-shrink-1,2026-12-20T19:30:00Z,12,aa00aa00aa00aa00,3,0.5000,0.1875\r\n"
    for name, text in zip(("competency.csv", "ratings.csv", "bias_model.csv"), (MIXED_CSV, RATINGS_CSV, model)):
        (tmp_path / name).write_text(text, encoding="utf-8", newline="")
    paths = phase2.find_exports(tmp_path)
    with pytest.raises(ValueError, match="version="):
        phase2.load_exports(paths)
    competency, _, _ = phase2.load_exports(paths, version=2)
    assert set(competency["practical_test_list_version"].dropna()) == {2}
