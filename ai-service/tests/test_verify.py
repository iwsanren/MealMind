import pytest

from app.schemas import Claim, ClaimField, ClaimSource, Constraints, Meal, Recommendation
from app.verify import (
    HIGH_PROTEIN_G_PER_SERVING,
    Severity,
    check_hard_constraints,
    check_reason_numbers,
    feedback_message,
    format_issues,
    verify,
)

KNOWN = {'DGA 2025-2030, "Prioritize Protein Foods at Every Meal"'}


def meal(**overrides) -> Meal:
    base = dict(id=1, name="Chicken Bowl", price=12.5, proteinG=38.0, calories=520, allergens=["milk"],
                healthGoal=["High Protein"], mealTime=["Dinner"])
    base.update(overrides)
    return Meal.model_validate(base)


def rec(*claims: Claim, meal_id=1) -> Recommendation:
    return Recommendation(meal_id=meal_id, meal_name="Chicken Bowl", reason="Because.", claims=list(claims))


_NUMERIC = {ClaimField.PRICE, ClaimField.WITHIN_BUDGET, ClaimField.PROTEIN_G, ClaimField.CALORIES}


def claim(field: ClaimField, value=None, source=ClaimSource.FROM_CANDIDATE, ref=None, text="x") -> Claim:
    """value is routed into the typed field the claim uses: number, allergen or tag."""
    typed = {}
    if field in _NUMERIC and value is not None:
        typed["number"] = float(str(value).lstrip("$"))
    elif field is ClaimField.ALLERGEN_FREE:
        typed["allergen"] = value
    elif field is ClaimField.TAG:
        typed["tag"] = value
    return Claim(text=text, source=source, field=field, guideline_ref=ref, **typed)


def codes(report):
    return [(i.code, i.severity) for i in report.issues]


def run(recommendation, meals=None, constraints=None):
    pool = {m.id: m for m in (meals or [meal()])}
    return verify(recommendation, pool, constraints or Constraints(), KNOWN)


def test_a_fully_correct_draft_has_no_issues():
    report = run(rec(claim(ClaimField.PRICE, "12.5"), claim(ClaimField.WITHIN_BUDGET, "15"),
                     claim(ClaimField.PROTEIN_G, "38"), claim(ClaimField.HIGH_PROTEIN),
                     claim(ClaimField.ALLERGEN_FREE, "shellfish"), claim(ClaimField.TAG, "high protein"),
                     claim(ClaimField.CALORIES, "520")),
                 constraints=Constraints(max_price=15, exclude_allergens=["shellfish"]))
    assert report.ok and report.issues == []


def test_a_meal_that_was_never_retrieved_fails_even_if_it_exists_elsewhere():
    report = run(rec(claim(ClaimField.PRICE, "1"), meal_id=99))
    assert codes(report) == [("MEAL_NOT_RETRIEVED", Severity.FAIL)] and not report.ok


def test_no_match_recommendations_are_valid_and_unchecked():
    r = Recommendation(meal_id=None, meal_name=None, reason="Nothing fits.", claims=[], no_match_reason="all too expensive")
    assert run(r).ok


@pytest.mark.parametrize("price, expected", [(15.0, []), (15.01, ["OVER_BUDGET"]), (None, ["PRICE_UNKNOWN"])])
def test_budget_is_inclusive_and_unknown_price_fails(price, expected):
    issues = check_hard_constraints(meal(price=price), Constraints(max_price=15))
    assert [i.code for i in issues] == expected


def test_allergen_constraint_fails_on_a_match_and_on_unknown_but_passes_on_known_none():
    c = Constraints(exclude_allergens=["shellfish"])
    assert [i.code for i in check_hard_constraints(meal(allergens=["shellfish", "wheat"]), c)] == ["CONTAINS_ALLERGEN"]
    assert [i.code for i in check_hard_constraints(meal(allergens=None), c)] == ["ALLERGENS_UNKNOWN"]
    assert check_hard_constraints(meal(allergens=[]), c) == []
    assert check_hard_constraints(meal(allergens=None), Constraints()) == []  # no constraint set, nothing to violate


@pytest.mark.parametrize("protein, expected", [(10.0, []), (9.9, ["PROTEIN_TOO_LOW"]), (None, ["PROTEIN_UNKNOWN"])])
def test_the_protein_minimum_is_inclusive_and_unknown_protein_fails(protein, expected):
    issues = check_hard_constraints(meal(proteinG=protein), Constraints(min_protein_g=10))
    assert [i.code for i in issues] == expected and all(i.severity is Severity.FAIL for i in issues)
    assert check_hard_constraints(meal(proteinG=protein), Constraints()) == []   # nothing was asked for


def test_a_dish_below_the_requested_protein_fails_although_all_its_claims_are_true():
    report = run(rec(claim(ClaimField.PROTEIN_G, "7")), [meal(proteinG=7.0)], Constraints(min_protein_g=10))
    assert codes(report) == [("PROTEIN_TOO_LOW", Severity.FAIL)] and not report.ok
    assert "7 g" in report.issues[0].message and "10 g" in report.issues[0].message


def test_numeric_claims_must_match_within_rounding():
    assert run(rec(claim(ClaimField.PRICE, "$12.50"))).ok
    assert codes(run(rec(claim(ClaimField.PRICE, "11")))) == [("PRICE_MISMATCH", Severity.FAIL)]
    assert codes(run(rec(claim(ClaimField.PROTEIN_G, "50")))) == [("PROTEIN_G_MISMATCH", Severity.FAIL)]
    assert codes(run(rec(claim(ClaimField.CALORIES, "900")))) == [("CALORIES_MISMATCH", Severity.FAIL)]
    assert codes(run(rec(claim(ClaimField.PRICE)))) == [("MISSING_VALUE", Severity.FAIL)]  # the number field was left empty


def test_within_budget_claim_fails_when_the_meal_costs_more():
    assert codes(run(rec(claim(ClaimField.WITHIN_BUDGET, "10")))) == [("OVER_BUDGET", Severity.FAIL)]


def test_high_protein_uses_the_fda_derived_threshold():
    assert HIGH_PROTEIN_G_PER_SERVING == 10.0
    assert run(rec(claim(ClaimField.HIGH_PROTEIN)), [meal(proteinG=10.0)]).ok
    assert codes(run(rec(claim(ClaimField.HIGH_PROTEIN)), [meal(proteinG=9.9)])) == [("NOT_HIGH_PROTEIN", Severity.FAIL)]


def test_claims_about_unknown_facts_are_unverifiable_warnings_not_passes():
    unknown = meal(price=None, proteinG=None, calories=None, allergens=None)
    report = run(rec(claim(ClaimField.PRICE, "10"), claim(ClaimField.HIGH_PROTEIN), claim(ClaimField.CALORIES, "400"),
                     claim(ClaimField.ALLERGEN_FREE, "milk")), [unknown])
    assert all(sev is Severity.UNVERIFIABLE for _, sev in codes(report)) and len(report.issues) == 4
    assert report.ok  # warnings alone do not fail the draft; hard constraints are what fail on unknowns


def test_the_original_mislabel_bug_a_guess_tagged_from_candidate_is_caught():
    # "does not contain any shellfish [FROM_CANDIDATE]" when the candidate data says nothing about allergens
    report = run(rec(claim(ClaimField.ALLERGEN_FREE, "shellfish")), [meal(allergens=None)])
    assert codes(report) == [("ALLERGENS_UNKNOWN", Severity.UNVERIFIABLE)]
    # and an unnamed, free-form candidate claim cannot hide behind the tag
    assert codes(run(rec(claim(ClaimField.OTHER, source=ClaimSource.FROM_CANDIDATE)))) == [("UNCHECKABLE_CANDIDATE_CLAIM", Severity.FAIL)]


def test_tag_claims_are_checked_case_insensitively_against_every_dimension():
    assert run(rec(claim(ClaimField.TAG, "dinner"))).ok
    assert codes(run(rec(claim(ClaimField.TAG, "Spicy")))) == [("TAG_NOT_ON_MEAL", Severity.FAIL)]


def test_guideline_claims_need_a_real_source_label_but_their_meaning_is_not_checked():
    ok = claim(ClaimField.OTHER, source=ClaimSource.FROM_GUIDELINE, ref='DGA 2025-2030, "Prioritize Protein Foods at Every Meal"')
    fake = claim(ClaimField.OTHER, source=ClaimSource.FROM_GUIDELINE, ref="Wikipedia, Protein")
    missing = claim(ClaimField.OTHER, source=ClaimSource.FROM_GUIDELINE)
    assert run(rec(ok)).ok
    assert codes(run(rec(fake))) == [("UNKNOWN_SOURCE", Severity.FAIL)]
    assert codes(run(rec(missing))) == [("UNKNOWN_SOURCE", Severity.FAIL)]


def test_preference_and_inferred_claims_are_never_checked():
    assert run(rec(claim(ClaimField.OTHER, source=ClaimSource.FROM_PREFERENCE),
                   claim(ClaimField.OTHER, source=ClaimSource.INFERRED))).ok


def test_issue_claim_index_points_at_the_offending_claim():
    report = run(rec(claim(ClaimField.PRICE, "12.5"), claim(ClaimField.PRICE, "99")))
    assert [i.claim_index for i in report.issues] == [1]


def test_recommendation_schema_rejects_inconsistent_drafts():
    with pytest.raises(ValueError, match="no_match_reason"):
        Recommendation(meal_id=None, meal_name=None, reason="x", claims=[])
    with pytest.raises(ValueError, match="claims must not be empty"):
        Recommendation(meal_id=1, meal_name="x", reason="x", claims=[])


@pytest.mark.parametrize("reason, expected", [
    ("Costs $12.50 and has 38 g of protein for 520 calories.", []),
    ("It has 38 grams of protein, well under your $15 budget.", []),          # 15 is the user's budget
    ("Packed with 45g of protein.", ["REASON_NUMBER_UNSUPPORTED"]),          # the meal has 38 g
    ("Only $9 tonight.", ["REASON_NUMBER_UNSUPPORTED"]),                      # the meal costs 12.5
    ("About 800 kcal.", ["REASON_NUMBER_UNSUPPORTED"]),
    ("A tasty dinner you will enjoy.", []),                                   # no figures, nothing to check
    ("Has 20 g of fat.", ["REASON_NUMBER_UNSUPPORTED"]),                      # no fat data exists, so any grams figure must be protein
    # Euro writings: marker before or after the number, decimal point or comma, symbol or word.
    ("Costs €12.50 and has 38 g of protein.", []),
    ("Costs 12,50 € and has 38 g of protein.", []),
    ("Costs 12.50 euros, under your 15 euro budget.", []),                    # 15 is the user's budget
    ("Costs 12,5 EUR.", []),
    ("Only €9 tonight.", ["REASON_NUMBER_UNSUPPORTED"]),                      # the meal costs 12.5
    ("Only 9,50 € tonight.", ["REASON_NUMBER_UNSUPPORTED"]),
    ("Only 9 euros tonight.", ["REASON_NUMBER_UNSUPPORTED"]),
    ("Has 520 calories in 2 courses.", []),                                   # a bare number is not a price
])
def test_numbers_written_in_the_reason_must_match_the_data(reason, expected):
    issues = check_reason_numbers(reason, meal(), Constraints(max_price=15))
    assert [i.code for i in issues] == expected


def test_a_figure_in_the_reason_cannot_be_supported_when_the_fact_is_unknown():
    assert [i.code for i in check_reason_numbers("Only $9.", meal(price=None), Constraints())] == ["REASON_NUMBER_UNSUPPORTED"]


def test_verify_applies_the_reason_check_to_the_recommended_meal():
    r = Recommendation(meal_id=1, meal_name="x", reason="Only $9!", claims=[claim(ClaimField.TAG, "dinner")])
    assert [i.code for i in run(r).issues] == ["REASON_NUMBER_UNSUPPORTED"]


# ---- "no allergen is listed" and the feedback wording ----

def test_no_listed_allergens_passes_only_for_a_known_empty_list():
    draft = rec(claim(ClaimField.NO_LISTED_ALLERGENS))
    assert codes(run(draft, [meal(allergens=[])])) == []
    unknown = run(draft, [meal(allergens=None)])
    assert codes(unknown) == [("ALLERGENS_UNKNOWN", Severity.FAIL)] and not unknown.ok   # null must block, not just warn
    listed = run(draft, [meal(allergens=["milk", "egg"])])
    assert codes(listed) == [("ALLERGENS_LISTED", Severity.FAIL)] and "egg, milk" in listed.issues[0].message


def test_an_allergen_free_claim_without_an_allergen_still_fails_and_the_hint_fits_the_data():
    draft = rec(claim(ClaimField.ALLERGEN_FREE))
    for allergens, suggests_the_new_field in (([], True), (["milk"], False), (None, False)):
        report = run(draft, [meal(allergens=allergens)])
        assert codes(report) == [("MISSING_VALUE", Severity.FAIL)]                       # code never fills the value in
        assert ("NO_LISTED_ALLERGENS" in report.issues[0].message) is suggests_the_new_field


def test_a_budget_claim_without_a_number_is_told_to_go_only_when_no_budget_is_in_force():
    draft = rec(claim(ClaimField.WITHIN_BUDGET))
    without = run(draft)
    assert codes(without) == [("MISSING_VALUE", Severity.FAIL)]
    assert "if the user stated no budget, remove this claim" in without.issues[0].message
    with_budget = run(draft, constraints=Constraints(max_price=15))
    assert codes(with_budget) == [("MISSING_VALUE", Severity.FAIL)]
    assert "remove" not in with_budget.issues[0].message


def test_the_feedback_names_the_claim_by_position_and_quotes_it():
    draft = rec(claim(ClaimField.PRICE, "12.5", text="It costs 12.50."), claim(ClaimField.PRICE, "99", text="Only 99!"))
    line = format_issues(run(draft).to_dict()["issues"], draft)
    assert line.startswith('[FAIL] PRICE_MISMATCH: claim 2 of 2 ("Only 99!"): claimed price 99')
    assert "It costs 12.50." not in line


def test_the_feedback_handles_issues_about_the_whole_answer_and_long_claims():
    draft = rec(claim(ClaimField.PRICE, "99", text="x" * 500))
    line = format_issues(run(draft, constraints=Constraints(max_price=5)).to_dict()["issues"], draft)
    whole, about_claim = line.split("; ")
    assert whole.startswith("[FAIL] OVER_BUDGET: 'Chicken Bowl' costs")
    assert "x" * 160 + '..."' in about_claim and "x" * 161 not in about_claim
    assert format_issues([], draft) == ""


# ---- feedback: a wrong claim about a good meal is not a reason to drop the meal ----

def _feedback(draft, meals=None, constraints=None, extra=()):
    return feedback_message(run(draft, meals, constraints).to_dict()["issues"] + list(extra), draft)


def test_when_only_the_wording_fails_the_model_is_told_to_keep_the_meal():
    draft = rec(claim(ClaimField.NO_LISTED_ALLERGENS, text="No allergens listed."))
    message = _feedback(draft, [meal(allergens=["milk"])], Constraints(exclude_allergens=["shellfish"], max_price=15))
    assert message.startswith('Verification failed: [FAIL] ALLERGENS_LISTED: claim 1 of 1 ("No allergens listed.")')
    assert "(meal_id 1) meets every hard constraint" in message and "Keep this meal" in message
    assert "meal_id null" not in message


def test_a_blocked_reason_or_an_unsupported_figure_also_counts_as_wording():
    risky = {"code": "RISK_BLOCKED", "severity": "FAIL", "claim_index": None, "message": "medical"}
    assert "Keep this meal" in _feedback(rec(claim(ClaimField.PRICE, "12.5")), extra=[risky])
    figure = Recommendation(meal_id=1, meal_name="x", reason="Only 9 euros!", claims=[claim(ClaimField.TAG, "dinner")])
    assert "Keep this meal" in _feedback(figure)


def test_when_the_meal_itself_fails_the_model_may_change_it_or_answer_nothing_fits():
    good_claim = rec(claim(ClaimField.PRICE, "12.5"))
    for meals, constraints in (([meal()], Constraints(max_price=10)), ([meal()], Constraints(exclude_allergens=["milk"])),
                               ([meal(allergens=None)], Constraints(exclude_allergens=["egg"])),
                               ([meal(proteinG=5.0)], Constraints(min_protein_g=10)), ([meal(id=2)], None)):
        message = _feedback(good_claim, meals, constraints)
        assert "choose another meal, or answer with meal_id null" in message and "Keep this meal" not in message
    # a hard-constraint failure wins over a wording failure in the same draft
    mixed = rec(claim(ClaimField.PRICE, "99"))
    assert "Keep this meal" not in _feedback(mixed, constraints=Constraints(max_price=10))


def test_a_claim_level_allergen_code_is_still_wording():
    # CONTAINS_ALLERGEN on a claim (claim_index set) is a wrong claim; without a matching limit the meal is fine
    message = _feedback(rec(claim(ClaimField.ALLERGEN_FREE, "milk")))
    assert "CONTAINS_ALLERGEN" in message and "Keep this meal" in message


def test_a_nothing_fits_answer_is_never_told_to_keep_a_meal():
    nothing = Recommendation(meal_id=None, meal_name=None, reason="Nothing fits.", claims=[], no_match_reason="budget")
    risky = {"code": "RISK_BLOCKED", "severity": "FAIL", "claim_index": None, "message": "medical"}
    assert "Keep this meal" not in feedback_message([risky], nothing)


def test_the_listed_allergens_hint_points_to_the_one_allergen_claim():
    issue = run(rec(claim(ClaimField.NO_LISTED_ALLERGENS)), [meal(allergens=["egg"])]).issues[0]
    assert "remove this claim" in issue.message and "use ALLERGEN_FREE with that allergen" in issue.message
