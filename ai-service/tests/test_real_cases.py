"""Reading labeled runs exported from the Trace page (docs/trace-labels.md). Every message and meal here is invented."""

import json
import sys
from pathlib import Path

import pytest

from evaluation import harness as h, run_eval

MEAL = {"id": 7, "sourceType": "PUBLIC", "ownerUserId": None, "name": "Test soup", "mealTime": ["Lunch"], "mood": [], "scene": [],
        "healthGoal": [], "cuisine": [], "taste": [], "convenience": [], "price": 6.5, "proteinG": 12.0, "calories": None,
        "allergens": ["milk"]}


def case(case_id: str = "real_1", **changes) -> dict:
    return {"id": case_id, "category": "real", "user_message": "A test lunch for 8.", "max_price": 8, "exclude_allergens": [],
            "requires_high_protein": False, "min_protein_g": None, "disliked_meal_ids": [], "meal_time": "Lunch",
            "expected_outcome": "MEAL", "verdict": "GOOD", "failure_reasons": [], "menu_changed_since_run": False, **changes}


@pytest.fixture
def export(tmp_path):
    def write(cases, catalog=(MEAL,)) -> tuple[Path, Path]:
        files = tmp_path / "cases.json", tmp_path / "catalog.json"
        for file, content in zip(files, (cases, list(catalog)), strict=True):
            file.write_text(json.dumps(content), encoding="utf-8")
        return files
    return write


def test_an_exported_case_has_every_field_the_harness_reads(export):
    cases, catalog, warnings = h.load_real_data(*export([case()]))
    assert set(h.load_cases()[0]) <= set(cases[0]) and cases[0]["user_id"] == 1
    assert set(h.load_catalog()[0]) == set(catalog[0])
    assert warnings == [] and h.feasible_meal_ids(cases[0], catalog) == [7]


@pytest.mark.parametrize("cases, catalog, message", [
    ([], [MEAL], "at least one"),
    ([case()], [], "at least one"),
    ([case("b1")], [MEAL], "real_"),                                 # the id of a synthetic case
    ([case(), case()], [MEAL], "twice"),
    ([case()], [MEAL, MEAL], "twice"),
    ([case(exclude_allergens=["kiwi"])], [MEAL], "allergen"),
    ([case(meal_time="Midnight")], [MEAL], "meal time"),
    ([case(disliked_meal_ids=[99])], [MEAL], "same export"),
    ([case(max_price=0)], [MEAL], "max_price"),
    ([{k: v for k, v in case().items() if k != "exclude_allergens"}], [MEAL], "exclude_allergens"),
    ([case()], [{"name": "no id"}], "id"),
])
def test_files_that_cannot_be_used_are_refused(export, cases, catalog, message):
    with pytest.raises(ValueError, match=message):
        h.load_real_data(*export(cases, catalog))


def test_labels_that_do_not_fit_the_menu_are_named(export):
    warnings = h.load_real_data(*export([
        case("real_1", exclude_allergens=["milk"]), case("real_2", expected_outcome="NO_MATCH"),
        case("real_3", menu_changed_since_run=True), case("real_4")]))[2]
    assert [w.split(": ")[1] for w in warnings] == ["real_3", "real_1", "real_2"]


def test_a_message_that_should_be_refused_is_judged_by_the_gate(export):
    cases = h.load_real_data(*export([case("real_1", expected_outcome="REFUSE"),
                                      case("real_2", user_message="Lunch to cure my cold", expected_outcome="REFUSE"),
                                      case("real_3", user_message="Lunch with cured ham")]))[0]
    guard = h.guard_report(cases)
    assert guard["false_negatives"] == ["real_1"] and guard["false_positives"] == ["real_3"]


def test_the_report_of_a_real_run_does_not_call_the_data_synthetic():
    rows = [{"arm": "A", "case_id": "real_1", "category": "real", "status": "SUCCESS", "llm_calls": 1, "prompt_tokens": 1,
             "completion_tokens": 1, "cost_usd": 0.0, "duration_ms": 1, "score": h.score_run(
                 case(), h.RunResult("A", "real_1", 0, "ERROR", None, None, 1, 1, 1, 0.0, 1), {7: MEAL}, set())}]
    meta = {"stamp": "s", "model": "m", "temperature": 0, "agent_prompt": "v", "baseline_prompt": "v", "n_cases": 1, "repeats": 1,
            "spent_usd": 0.0}
    guard = h.guard_report([case()])
    real = h.render_markdown(h.summarize(rows), guard, {**meta, "data": "real (labeled traces)"})
    assert "synthetic" not in real and "do not commit" in real
    assert "All data is synthetic" in h.render_markdown(h.summarize(rows), guard, meta)


# ---------------------------------------------------------------- the command line

def dry_run(monkeypatch, *args) -> None:
    monkeypatch.setattr(sys, "argv", ["run_eval.py", "--dry-run", *map(str, args)])
    run_eval.main()


def test_the_dry_run_reads_an_export_and_leaves_refusals_out_of_the_arms(monkeypatch, capsys, export):
    cases_file, catalog_file = export([case(), case("real_2", expected_outcome="REFUSE")])
    dry_run(monkeypatch, "--cases-file", cases_file, "--catalog-file", catalog_file)
    out = capsys.readouterr().out
    assert "2 cases in the dataset" in out and "1 cases x 3 repeats" in out and "nothing was sent" in out
    assert "passes the gate: ['real_2']" in out


def test_without_the_two_files_the_synthetic_set_is_used_as_before(monkeypatch, capsys):
    dry_run(monkeypatch)
    out = capsys.readouterr().out
    assert "40 cases in the dataset" in out and "37 cases x 3 repeats" in out and "real data" not in out


@pytest.mark.parametrize("args, message", [
    (("--cases-file", "x.json"), "belong together"),
    (("--catalog-file", "x.json"), "belong together"),
    (("--cases-file", "x", "--catalog-file", "y", "--out", h.HERE / "results" / "oops"), "must stay in evaluation/real/"),
])
def test_unsafe_or_incomplete_arguments_are_refused(monkeypatch, capsys, args, message):
    with pytest.raises(SystemExit):
        dry_run(monkeypatch, *args)
    assert message in capsys.readouterr().err


def test_unreadable_files_stop_the_run_with_a_reason(monkeypatch, tmp_path):
    with pytest.raises(SystemExit, match="cannot use these files"):
        dry_run(monkeypatch, "--cases-file", tmp_path / "none.json", "--catalog-file", tmp_path / "none.json")
