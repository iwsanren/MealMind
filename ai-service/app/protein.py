"""Reads a protein requirement out of the user's own words with fixed rules, so the verifier can enforce it.

The model is never asked for it: a model that overlooks the requirement would overlook reporting it too. The result is a
minimum in grams per serving, or None when the user stated none.

What the two possible mistakes cost: a missed requirement shows a low-protein dish to someone who asked for protein; an
invented one costs correction rounds and, at worst, a wrong "nothing fits". So a phrase is only ignored when it is
clearly negated. Not covered on purpose: upper limits ("under 20 g"), rough figures ("about 30 g"), daily totals
("120 g a day") and grams that do not mention protein.
"""

import re

from app.verify import HIGH_PROTEIN_G_PER_SERVING

_NUMBER = r"(?P<grams>\d+(?:\.\d+)?)"
_UNIT = r"\s?-?\s?(?:g|gr|gms?|grams?)\b"

# "40 grams of protein", "40g+ protein", "30-40 g of lean protein" (a range counts from its lower end)
_GRAMS_THEN_PROTEIN = re.compile(
    r"(?<![\d.])" + _NUMBER + r"(?:\s?(?:-|–|to|and)\s?\d+(?:\.\d+)?)?\s?\+?" + _UNIT
    + r"\+?(?:\s+or\s+more)?(?:\s+of)?(?:\s+(?!and\b|or\b|with\b|low\b|no\b)[a-z]+)?\s+protein\b")
# "protein: 35 g", "protein of 40 g", "protein, at least 30 g", "protein should be over 25 g"
_PROTEIN_THEN_GRAMS = re.compile(
    r"\bprotein(?:\s*[:=]\s*|\s+of\s+|[^.;!?\d]{0,25}?\b(?:at\s+least|minimum(?:\s+of)?|min|over|above|more\s+than)\s+"
    r"|[^.;!?\d]{0,25}?>=?\s*)" + _NUMBER + _UNIT + r"(?!\s+(?:of\s+)?(?:carb|fat|fib|sugar|portion|serving))")

# In front of a figure these make it a ceiling or a guess, not a minimum ...
_NOT_A_MINIMUM = re.compile(
    r"(?:\b(?:under|below|less\s+than|fewer\s+than|at\s+most|no\s+more\s+than|not\s+more\s+than|up\s+to"
    r"|max(?:imum)?(?:\s+of)?|around|about|roughly|approximately)|[~<]=?)\s*$")
# ... unless they are turned around ("no less than 40 g", "nothing under 30 g").
_TURNED_AROUND = re.compile(r"\b(?:no|not|nothing|never)\s+(?:under|below|less\s+than|fewer\s+than)\s*$")
_DAILY = re.compile(r"\bdaily\b|(?:\b(?:per|a|each|every)\s+|/\s?)day\b|\bper\s+kg\b|/\s?kg\b")

# Words for "a lot of protein" without a figure. They mean the FDA-derived threshold the HIGH_PROTEIN claim uses.
_HIGH_PROTEIN = re.compile(
    r"\bhigh(?:er)?[\s-]+(?:in[\s-]+)?protein\b"
    r"|\bprotein[\s-]+(?:rich|packed|heavy)\b|\b(?:rich\s+in|packed\s+with)\s+protein\b"
    r"|\b(?:lots|plenty|loads|a\s+lot)\s+of\s+protein\b|\bbig[\s-]+protein\b"
    r"|\bmuscle[\s-]+(?:gain|building)\b|\b(?:gain|build)(?:ing)?\s+muscles?\b")

# A negation counts only when nothing but filler words stands between it and the phrase: "I don't need high protein" is
# negated; "no wheat, high protein" and "not only high protein" are not.
_FILLER = (r"(?:a|an|any|anything|something|the|too|very|that|so|really|necessarily|particularly|especially|need|needs"
           r"|want|wanting|have|has|to|be|care|if|whether|it|it's|is|about|for|looking|after|of|fan|in|mood|focus|on)")
_NEGATED_BEFORE = re.compile(
    r"(?:(?<!why\s)\bnot|\bno|n't|\bdont|\bdoesnt|\bcannot|\bnever|\bnothing|\bwithout|\bavoid(?:ing)?"
    r"|\binstead\s+of|\brather\s+than|\bother\s+than|\banything\s+but)\s+(?:" + _FILLER + r"\s+)*$")
_NEGATED_AFTER = re.compile(
    r"^(?:\s+(?:meals?|food|dish(?:es)?|options?))?\s+(?:(?:is|are)\s+)?(?:(?:not|isn't|aren't)\s+(?:needed|necessary|required"
    r"|important|a\s+must|a\s+priority|essential)|(?:doesn't|does\s+not|don't)\s+matter|optional)\b")


def _sentence_around(text: str, start: int, end: int) -> str:
    left = max(text.rfind(mark, 0, start) for mark in ".;!?\n") + 1
    rights = [i for i in (text.find(mark, end) for mark in ".;!?\n") if i != -1]
    return text[left:min(rights, default=len(text))]


def min_protein_from(message: str) -> float | None:
    """The least protein per serving (g) the user asked for; the strictest one when several are stated."""
    text = message.lower().replace("’", "'")
    minimums: list[float] = []

    for pattern in (_GRAMS_THEN_PROTEIN, _PROTEIN_THEN_GRAMS):
        for match in pattern.finditer(text):
            before = text[:match.start("grams")]
            if _NOT_A_MINIMUM.search(before) and not _TURNED_AROUND.search(before):
                continue
            if _NEGATED_BEFORE.search(before) or _DAILY.search(_sentence_around(text, *match.span())):
                continue
            minimums.append(float(match.group("grams")))

    for match in _HIGH_PROTEIN.finditer(text):
        if not _NEGATED_BEFORE.search(text[:match.start()]) and not _NEGATED_AFTER.search(text[match.end():]):
            minimums.append(HIGH_PROTEIN_G_PER_SERVING)

    return max(minimums, default=None)
