"""The rule that decides whether a new evaluation run differs from two runs of the old version (no model, no network)."""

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
