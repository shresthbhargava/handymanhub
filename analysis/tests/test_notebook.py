"""The notebook is committed without outputs and runs from top to bottom."""
import pathlib

import nbformat
from nbclient import NotebookClient

HERE = pathlib.Path(__file__).resolve().parents[1]
NOTEBOOK = HERE / "phase2_analysis.ipynb"


def read():
    return nbformat.read(NOTEBOOK, as_version=4)


def test_the_committed_notebook_has_no_outputs():
    # No data and no results, synthetic or real, are committed.
    for cell in read().cells:
        if cell.cell_type == "code":
            assert cell.outputs == [], cell.source[:60]
            assert cell.execution_count is None, cell.source[:60]


def test_the_dry_run_comes_first_and_says_it_is_synthetic():
    cells = read().cells
    first_code = next(c for c in cells if c.cell_type == "code" and "synthetic.generate" in c.source)
    index = cells.index(first_code)
    assert all("load_competency(" not in c.source for c in cells[:index])
    assert "SYNTHETIC" in cells[index - 1].source  # the markdown just before it
    assert "SYNTHETIC" in first_code.source


def test_the_notebook_runs(tmp_path, monkeypatch):
    # An empty folder: the pilot section must skip, and never read real exports.
    monkeypatch.setenv("HUNARSETU_EXPORT_DIR", str(tmp_path))
    nb = read()
    NotebookClient(nb, timeout=600, kernel_name="python3",
                   resources={"metadata": {"path": str(HERE)}}).execute()
    printed = "".join(o.get("text", "") for c in nb.cells if c.cell_type == "code" for o in c.outputs)
    assert "SYNTHETIC DATA" in printed
    assert "PRIMARY task_score" in printed
    assert "pilot analysis skipped" in printed
    errors = [o for c in nb.cells if c.cell_type == "code" for o in c.outputs if o.output_type == "error"]
    assert errors == []


def test_the_pilot_section_reads_exports_from_the_data_folder(tmp_path, monkeypatch):
    # Synthetic files stand in for the exports here; the folder is given by
    # HUNARSETU_EXPORT_DIR so that nothing is written under analysis/data/.
    import synthetic
    pilot = synthetic.generate(n_workers=8, n_tasks=3, seed=51)
    (tmp_path / "hunarsetu-competency-2027-03-16.csv").write_text(pilot.competency_csv, encoding="utf-8", newline="")
    (tmp_path / "hunarsetu-ratings-2027-03-16.csv").write_text(pilot.ratings_csv, encoding="utf-8", newline="")
    (tmp_path / "hunarsetu-bias-model-2027-03-16.csv").write_text(pilot.bias_model_csv, encoding="utf-8",
                                                                  newline="")
    monkeypatch.setenv("HUNARSETU_EXPORT_DIR", str(tmp_path))
    nb = read()
    NotebookClient(nb, timeout=600, kernel_name="python3",
                   resources={"metadata": {"path": str(HERE)}}).execute()
    printed = "".join(o.get("text", "") for c in nb.cells if c.cell_type == "code" for o in c.outputs)
    assert "PILOT DATA" in printed
    assert "pilot analysis skipped" not in printed
