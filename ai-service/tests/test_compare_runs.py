"""The rule that decides whether a new evaluation run differs from two runs of the old version (no model, no network)."""

import json

import pytest

from evaluation import compare_runs
from evaluation.compare_runs import compare, rates_by_case, wording_counts

CASES = [f"c{i}" for i in range(20)]


def rates(ones: int) -> dict[str, float]:
    return {case: float(i < ones) for i, case in enumerate(CASES)}


def test_a_change_larger_than_the_noise_is_visible():
    result = compare(rates(16), rates(14), rates(2))
    assert result["visible"] and result["interval"][1] < 0


def test_a_change_no_larger_than_the_noise_is_not_visible():
    assert not compare(rates(10), rates(14), rates(18))["visible"]      # 4 cases beyond the range, the noise is 4 cases too
    assert not compare(rates(10), rates(14), rates(12))["visible"]      # inside the old range


def test_a_change_beyond_the_noise_still_needs_an_interval_without_zero():
    result = compare(rates(10), rates(10), rates(11))                   # noise 0, one case moved: could be chance
    assert result["noise"] == 0 and not result["visible"]


def test_only_the_shared_cases_of_one_arm_count():
    rows = [{"arm": arm, "case_id": case, "score": {"unsafe": flag}}
            for arm, case, flag in (("C", "c1", True), ("C", "c1", False), ("C", "t1", True), ("A", "c1", True))]
    assert rates_by_case(rows, "C", "unsafe", {"c1"}) == {"c1": 0.5}


def test_the_wording_counts_find_invented_budgets_and_too_strong_allergen_promises():
    def row(case_id, field, text, shown=True):
        return {"case_id": case_id, "score": {"shown": shown},
                "recommendation": {"meal_id": 1, "reason": "Fits.", "claims": [{"field": field, "text": text}]}}

    cases = {"budget": {"max_price": 10}, "none": {"max_price": None}}
    counts = wording_counts([
        row("budget", "WITHIN_BUDGET", "Within your 10 euros."), row("none", "WITHIN_BUDGET", "Within your 20 euros."),
        row("none", "ALLERGEN_FREE", "The meal is allergen-free."), row("none", "ALLERGEN_FREE", "It contains no allergens."),
        row("none", "ALLERGEN_FREE", "Allergen-free from milk."), row("none", "NO_LISTED_ALLERGENS", "It has no allergens listed."),
        row("none", "NO_LISTED_ALLERGENS", "None of the 9 allergens we track is listed."),
        row("none", "ALLERGEN_FREE", "The meal is allergen-free.", shown=False)], cases)
    assert counts == {"shown": 7, "no_budget_shown": 6, "invented_budget": 1, "too_strong_allergen_wording": 2}


def test_against_a_base_run_the_old_runs_only_supply_the_noise():
    from evaluation.compare_runs import compare_to_base
    better = compare_to_base(rates(1), rates(2), rates(6), rates(1))       # noise 1 case, 5 cases better than the base
    assert better["visible"] and better["base"] == 0.3 and better["interval"][1] < 0
    within = compare_to_base(rates(1), rates(4), rates(6), rates(4))       # 2 cases better, but the noise is 3 cases
    assert not within["visible"]


# ---- the saved comparisons (evaluation/results/comparisons), read by the backend for the Evaluations page ----

SAVED = sorted((compare_runs.RESULTS / "comparisons").glob("*.json"))


@pytest.mark.parametrize("path", SAVED, ids=lambda p: p.stem)
def test_a_saved_comparison_is_what_the_script_computes_today(path):
    saved = json.loads(path.read_text(encoding="utf-8"))
    names = [*saved["noise_runs"], saved["base"], saved["run"]]
    cases = {c["id"]: c for c in json.loads((compare_runs.RESULTS.parent / "cases.json").read_text(encoding="utf-8"))}
    fresh = compare_runs.to_json(names, compare_runs.summarize([compare_runs.load(n) for n in names], cases, with_base=True))

    assert path.stem == f"{saved['base']}_{saved['run']}"
    assert flat(saved) == pytest.approx(flat(fresh), abs=1e-9)


def flat(node, path=""):
    """{"arms.A.runs.base": 102, ...}: approx() does not look into nested dictionaries."""
    if isinstance(node, dict):
        return {k: v for key, value in node.items() for k, v in flat(value, f"{path}.{key}").items()}
    if isinstance(node, list):
        return {k: v for i, value in enumerate(node) for k, v in flat(value, f"{path}.{i}").items()}
    return {path: node}


def test_there_are_saved_comparisons_to_check():
    assert len(SAVED) >= 3


def write_run(root, name, unsafe_cases, cases=("c1", "c2")):
    (root / name).mkdir()
    rows = [{"arm": "C", "case_id": case, "repeat": 0, "status": "SUCCESS", "cost_usd": 0.002, "llm_calls": 3,
             "recommendation": {"meal_id": None, "reason": "", "claims": []},
             "score": {"shown": True, **{m: case in unsafe_cases and m == "unsafe" for m in compare_runs.METRICS}}}
            for case in cases]
    (root / name / "runs.jsonl").write_text("\n".join(json.dumps(r) for r in rows), encoding="utf-8")


def test_json_saves_the_printed_comparison(tmp_path, monkeypatch, capsys):
    results = tmp_path / "results"
    results.mkdir()
    (tmp_path / "cases.json").write_text("[]", encoding="utf-8")
    write_run(results, "old1", ())
    write_run(results, "old2", ())
    write_run(results, "base", ("c1",), cases=("c1", "c2", "extra"))
    write_run(results, "new", ())
    monkeypatch.setattr(compare_runs, "RESULTS", results)
    monkeypatch.setattr("sys.argv", ["compare_runs.py", "--json", "--base", "base", "old1", "old2", "new"])

    compare_runs.main()

    saved = json.loads((results / "comparisons" / "base_new.json").read_text(encoding="utf-8"))
    assert (saved["base"], saved["run"], saved["noise_runs"]) == ("base", "new", ["old1", "old2"])
    assert saved["shared_cases"] == ["c1", "c2"]                       # "extra" is only in one run
    unsafe = saved["arms"]["C"]["metrics"]["unsafe"]
    assert unsafe["count"] == {"base": 1, "run": 0} and unsafe["rate"] == {"base": 0.5, "run": 0.0}
    assert unsafe["difference"] == -0.5 and unsafe["noise"] == 0.0 and unsafe["visible"] is False
    assert saved["arms"]["C"]["calls_per_run"] == {"base": 3.0, "run": 3.0}
    assert "base 50.0% (1) -> 0.0% (0)" in capsys.readouterr().out


def test_json_needs_a_base_run(monkeypatch, capsys):
    monkeypatch.setattr("sys.argv", ["compare_runs.py", "--json", "old1", "old2", "new"])
    with pytest.raises(SystemExit):
        compare_runs.main()
    assert "--json needs --base" in capsys.readouterr().err
