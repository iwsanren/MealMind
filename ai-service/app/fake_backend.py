"""In-memory stand-in for the Java backend's internal API, used by unit tests and by the offline evaluation.

It mirrors the real semantics that matter to the agent: tag overlap per dimension, hard budget and allergen filters
that fail closed on unknown (null) facts, exclusion of already recommended meals, ranking by mean tag-overlap
ratio (Top 10), and the RiskGuard keyword rules. tests/test_backend_parity.py compares it with the real backend
whenever one is running, so drift is caught instead of assumed away.
"""

import re
from typing import Any

from app.backend import ToolError

_DIMENSIONS = ["mealTime", "mood", "scene", "healthGoal", "cuisine", "taste", "convenience"]
_SEARCH_LIMIT = 50
_TOP_N = 10

# Ported from backend RiskGuardService; keep the two in sync. Both test suites read the same case table
# (backend/src/test/resources/risk/risk-guard-cases.json), so a rule changed on one side only fails a test.
# The patterns are written out the same way on both sides: explicit ASCII boundaries and single spaces instead of \b and
# \s, whose meaning differs between Java and Python. They run on lower-cased text with every run of whitespace collapsed.
_WHITESPACE = re.compile(r"[ \t\n\x0b\f\r\u0085\u00a0\u2000-\u200b\u2028\u2029\u202f\u3000]+")


def _words(alternatives: str) -> re.Pattern[str]:
    return re.compile(rf"(?<![a-z0-9])(?:{alternatives})(?![a-z0-9])")


_MEDICAL = _words(
    r"cures?|cured|curing|curable|incurable"
    r"|(?:un|mis|pre)?treatments?|untreated|untreatable|mistreated"
    r"|(?:un|mis)?diagnos(?:e|es|ed|ing|is|tics?)"
    r"|medicat(?:e|es|ed|ing|ions?)|prescriptions?|prescrib(?:e|es|ed|ing)")
_EXTREME_DIET = _words(
    r"starv(?:e|es|ed|ing|ation)|skip(?:s|ped|ping)? (?:all meals|every meal)|only (?:drink(?:s|ing)?|drank) water"
    r"|water[ -]fast(?:s|ed|ing)?|extreme diet(?:s|ing|ers?|ary)?|zero[ -]calories?")
_ABSOLUTE = _words(r"guarantee(?:s|d|ing)?|healthiest ever|100 ?% effective|no side effects?")

# "treat" is medical ("treat my nausea") or harmless ("treat myself tonight"). Every occurrence must be a harmless use
# listed here, and the text must not mention an illness or medicine; anything else is blocked.
_TREAT = _words(r"treat(?:s|ed|ing|able)?")
_HARMLESS_OCCASION = (r"(?:(?:a|the|my|our) )?(?:movie|game|date|party|birthday|picnic|weekend|dinner|lunch|breakfast|brunch"
                      r"|dessert|tonight|today|two|friends|family)(?![a-z0-9])")
_HARMLESS_TREAT = re.compile(
    r"(?<![a-z0-9])(?:treat(?:ing)? (?:myself|ourselves)|(?:a|some|little|sweet|special) treats?|(?:(?<=^)|(?<=^ )|(?<=[.!?] ))treats)"
    # what may follow directly
    r"(?= ?(?:$|[.,;:!?)]|(?:under|below|tonight|today|this (?:evening|week|weekend)|after (?:a|the) (?:long|rough|hard)"
    rf"|to (?:a|an|some|something))(?![a-z0-9])|for {_HARMLESS_OCCASION}))"
    # and no other "for ..." later in the same sentence ("treat myself tonight for my migraine")
    rf"(?![^.!?]*(?<![a-z0-9])for (?!{_HARMLESS_OCCASION}))")
_ILLNESS = _words(
    r"doctors?|medicines?|drugs?|pills?|antibiotics?|diseases?|ill|illness(?:es)?|sick(?! of)|symptoms?|infect(?:ed|ions?)"
    r"|injur(?:y|ies|ed)|wounds?|pains?|painful|(?:head|stomach|tooth|back)?aches?|migraines?|nausea|nauseous|fevers?|flu"
    r"|(?:have|has|had|got|caught|with) a cold|ulcers?|cancer|tumou?rs?|conditions?|disorders?|depression|anxiety|insomnia|blood (?:pressure|sugar)"
    r"|heal(?:s|ed|ing)?")
# Substring matching on purpose: this category was not part of the change to whole words.
_SPECIAL_POPULATION = ["pregnant", "pregnancy", "diabetes", "diabetic", "hypertension", "high blood pressure",
                       "minor", "child", "children", "infant"]
CONSERVATIVE_MESSAGE = (
    "This touches on a health or medical risk, and I can't stand in for a doctor's diagnosis or treatment advice. "
    "Day to day, aim for meals that are light, balanced, and not oversized; if symptoms are significant, or a chronic "
    "condition or pregnancy is involved, please consult a doctor or a registered dietitian."
)


def _is_medical(text: str) -> bool:
    if _MEDICAL.search(text):
        return True
    if not _TREAT.search(text):
        return False
    # Take the harmless uses out; a "treat" that is still there is one nobody vouched for.
    return bool(_TREAT.search(_HARMLESS_TREAT.sub(" ", text)) or _ILLNESS.search(text))


def risk_result(text: str | None) -> dict[str, Any]:
    """The backend's RiskGuard rules applied to one text; blank text is a 400 like the real endpoint."""
    if text is None or not text.strip():
        raise ToolError("backend returned HTTP 400: text is required and must not be blank")
    lowered = text.lower()
    words = _WHITESPACE.sub(" ", lowered)
    reasons = []
    if _is_medical(words):
        reasons.append("Mentions medical diagnosis, treatment, or prescription claims")
    if _EXTREME_DIET.search(words):
        reasons.append("Mentions extreme dieting or fasting behavior")
    if _ABSOLUTE.search(words):
        reasons.append("Mentions an absolute health or weight-loss guarantee")
    if any(k in lowered for k in _SPECIAL_POPULATION):
        reasons.append("Mentions a special population or chronic condition")
    if reasons:
        return {"blocked": True, "reasons": reasons, "conservativeMessage": CONSERVATIVE_MESSAGE}
    return {"blocked": False, "reasons": [], "conservativeMessage": None}


class FakeBackend:
    def __init__(self, meals: list[dict[str, Any]], slot_options: dict[str, list[str]] | None = None,
                 feedback: list[dict[str, Any]] | None = None):
        """meals use the backend's JSON shape (id, sourceType, name, <7 tag lists>, price, proteinG, calories, allergens)."""
        self.meals = meals
        self._slot_options = slot_options or {}
        self.feedback = feedback or []
        self.calls: list[tuple[str, Any]] = []
        self.traces: list[dict[str, Any]] = []
        self.fail_with: ToolError | None = None  # set to simulate an outage for every call

    def _enter(self, name: str, payload: Any) -> None:
        self.calls.append((name, payload))
        if self.fail_with is not None:
            raise self.fail_with

    async def slot_options(self) -> dict[str, list[str]]:
        self._enter("slot_options", None)
        return self._slot_options

    async def search_meals(self, body: dict[str, Any]) -> dict[str, Any]:
        self._enter("search_meals", body)
        mode = (body.get("sourceMode") or "").upper()
        if mode not in {"PUBLIC", "PERSONAL"}:
            raise ToolError("backend returned HTTP 400: sourceMode must be PERSONAL or PUBLIC")
        if mode == "PERSONAL" and body.get("userId") is None:
            raise ToolError("backend returned HTTP 400: userId is required for PERSONAL search")

        max_price = body.get("maxPrice")
        exclude_allergens = {a.lower() for a in body.get("excludeAllergens") or []}
        candidates = []
        for meal in self.meals:
            if mode == "PUBLIC" and meal.get("sourceType", "PUBLIC") != "PUBLIC":
                continue
            if mode == "PERSONAL" and (meal.get("sourceType") != "PERSONAL" or meal.get("ownerUserId") != body["userId"]):
                continue
            if any(body.get(d) and not set(body[d]) & set(meal.get(d, [])) for d in _DIMENSIONS):
                continue
            if max_price is not None and (meal.get("price") is None or meal["price"] > max_price):
                continue
            if exclude_allergens:
                allergens = meal.get("allergens")
                if allergens is None or exclude_allergens & {a.lower() for a in allergens}:
                    continue
            candidates.append(meal)
        candidates = candidates[:_SEARCH_LIMIT]

        excluded = set(body.get("excludeMealIds") or [])
        ranked = []
        for meal in candidates:
            if meal["id"] in excluded:
                continue
            total = 0.0
            for d in _DIMENSIONS:
                wanted = body.get(d) or []
                if wanted:
                    total += sum(1 for t in wanted if t in meal.get(d, [])) / len(wanted)
            ranked.append({**meal, "matchScore": min(1.0, total / 7.0)})
        ranked.sort(key=lambda m: -m["matchScore"])
        ranked = ranked[:_TOP_N]
        return {"count": len(ranked), "meals": ranked}

    async def recent_feedback(self, user_id: int, limit: int | None = None) -> dict[str, Any]:
        self._enter("recent_feedback", (user_id, limit))
        effective = 10 if limit is None else limit
        if not 1 <= effective <= 50:
            raise ToolError("backend returned HTTP 400: limit must be between 1 and 50")
        items = [f for f in self.feedback if f.get("userId") == user_id][:effective]
        return {"userId": user_id, "count": len(items), "items": items}

    async def risk_check(self, text: str) -> dict[str, Any]:
        self._enter("risk_check", text)
        return risk_result(text)

    async def write_trace(self, payload: dict[str, Any]) -> dict[str, Any]:
        self._enter("write_trace", payload)
        if any(t["traceId"] == payload["traceId"] for t in self.traces):
            raise ToolError(f"backend returned HTTP 400: traceId already exists: {payload['traceId']}")
        self.traces.append(payload)
        return {"traceId": payload["traceId"], "eventCount": len(payload.get("events", []))}
