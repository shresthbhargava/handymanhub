"""Phase 2 pilot analysis: does the VCI rank-correlate with blinded practical tests?

Reads only the two pilot exports, ``competency.csv`` and ``ratings.csv``, as
``PilotExportService`` writes them. Every function here is a pure function of
those rows. See README.md for what each number means and which one is primary.
"""
from __future__ import annotations

from dataclasses import dataclass

import numpy as np
import pandas as pd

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
