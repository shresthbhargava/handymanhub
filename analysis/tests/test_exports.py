"""Reading the two pilot exports exactly as PilotExportService writes them."""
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
    competency, ratings = java_headers()
    assert list(phase2.COMPETENCY_COLUMNS) == competency
    assert list(phase2.RATINGS_COLUMNS) == ratings


COMPETENCY_CSV = (
    "worker_pid,trade_code,task_code,difficulty,safety_critical,task_score,task_score_raw,bias_model,"
    "n_eff,counted_evidence,practical_test_score,practical_test_date\r\n"
    "4b72bbcbe6a34994,ELEC,ELEC-EARTH,3,true,0.750003,0.781250,dev-shrink-1 run 7,"
    "3.000000,4,72,2026-12-20T10:15:30Z\r\n"
    "4b72bbcbe6a34994,ELEC,ELEC-MCB,2,false,0.500000,0.500000,dev-shrink-1 run 7,"
    "0.000000,0,,\r\n"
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


def test_ratings_cells_get_their_types():
    df = phase2.load_ratings(io.StringIO(RATINGS_CSV))
    assert len(df) == 2
    assert df.iloc[0]["rating"] == 4
    assert pd.isna(df.iloc[1]["rating"])
    assert df.iloc[0]["superseded"] == False  # noqa: E712
    assert df.iloc[1]["superseded"] == True  # noqa: E712
    assert df.iloc[0]["assessed_at"] == pd.Timestamp("2026-12-01T09:00:00.123456Z")
    assert df.iloc[1]["decision"] == "REJECTED"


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
          "hunarsetu-ops-report-7d-2027-03-16.csv")
    assert phase2.find_exports(tmp_path) == (tmp_path / "hunarsetu-competency-2027-03-16.csv",
                                             tmp_path / "hunarsetu-ratings-2027-03-16.csv")


def test_the_plain_names_are_found(tmp_path):
    touch(tmp_path, "competency.csv", "ratings.csv")
    assert phase2.find_exports(tmp_path) == (tmp_path / "competency.csv", tmp_path / "ratings.csv")


def test_no_exports_is_none(tmp_path):
    assert phase2.find_exports(tmp_path) is None
    assert phase2.find_exports(tmp_path / "missing") is None


def test_one_file_without_the_other_is_an_error(tmp_path):
    touch(tmp_path, "hunarsetu-competency-2027-03-16.csv")
    with pytest.raises(ValueError, match="ratings"):
        phase2.find_exports(tmp_path)


def test_two_candidates_for_one_file_is_an_error(tmp_path):
    touch(tmp_path, "hunarsetu-competency-2027-03-16.csv", "hunarsetu-competency-2027-03-17.csv",
          "hunarsetu-ratings-2027-03-16.csv")
    with pytest.raises(ValueError, match="2027-03-17"):
        phase2.find_exports(tmp_path)
