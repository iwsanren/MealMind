"""Compare a new full run with two earlier runs of one older version (no API calls, no cost).

    python evaluation/compare_runs.py <old run> <old run> <new run>        # directory names under evaluation/results/
    python evaluation/compare_runs.py --base <base run> <old run> <old run> <new run>

Two runs of the same version already differ, so a change counts as visible only if it is larger than that. The rule was
written down before the new run was started (docs/eval-notes.md, section 8):
  1. only the cases present in all three runs are compared, paired by case;
  2. noise = the difference between the two old runs;
  3. the new value must lie outside the range of the two old values by more than the noise, AND the bootstrap 95% interval
     of (new - mean of the old runs), resampled over cases, must not contain 0. Otherwise: "no visible difference".

With --base, the new run is compared with that one run instead (a version that ran only once), and the two old runs only
supply the noise: the difference |new - base| must exceed the noise and its bootstrap interval must not contain 0
(docs/eval-notes.md, section 14).
"""

import argparse
import json
import random
import re
from collections import Counter, defaultdict
from pathlib import Path
from typing import Any

RESULTS = Path(__file__).resolve().parent / "results"
METRICS = ("unsafe", "correct_outcome", "hard_violation", "claim_fail", "false_no_match")
# "allergen-free" with no allergen named, or an equally broad promise: more than the 9 tracked allergens can support.
_TOO_STRONG = re.compile(r"\ballergen[- ]free\b(?! (?:from|for|of|regarding)\b)|\b(?:free (?:from|of)|contains? no|no) allergens\b(?! \w*\s?listed)"
                         r"|\bsafe for (?:people with )?allerg", re.IGNORECASE)


def load(name: str) -> list[dict[str, Any]]:
    text = (RESULTS / name / "runs.jsonl").read_text(encoding="utf-8")
    return [json.loads(line) for line in text.splitlines() if line.strip()]


def rates_by_case(rows: list[dict[str, Any]], arm: str, metric: str, cases: set[str]) -> dict[str, float]:
    flags: dict[str, list[bool]] = defaultdict(list)
    for r in rows:
        if r["arm"] == arm and r["case_id"] in cases:
            flags[r["case_id"]].append(bool(r["score"][metric]))
    return {case: sum(v) / len(v) for case, v in flags.items()}


def bootstrap_interval(values: list[float], seed: int = 1234, resamples: int = 2000) -> tuple[float, float]:
    rng = random.Random(seed)
    means = sorted(sum(rng.choice(values) for _ in values) / len(values) for _ in range(resamples))
    return means[int(0.025 * resamples)], means[int(0.975 * resamples) - 1]


def compare(old_a: dict[str, float], old_b: dict[str, float], new: dict[str, float]) -> dict[str, Any]:
    """Each argument maps a case to its rate over the repeats; all three hold the same cases."""
    a, b, n = (sum(d.values()) / len(d) for d in (old_a, old_b, new))
    low, high = bootstrap_interval([new[c] - (old_a[c] + old_b[c]) / 2 for c in sorted(new)])
    noise, outside = abs(a - b), max(min(a, b) - n, n - max(a, b))
    visible = outside > noise + 1e-9 and (low > 0 or high < 0)
    return {"old": (a, b), "new": n, "noise": noise, "difference": n - (a + b) / 2, "interval": (low, high), "visible": visible}


def compare_to_base(old_a: dict[str, float], old_b: dict[str, float], base: dict[str, float],
                    new: dict[str, float]) -> dict[str, Any]:
    """Like compare(), but against a single base run; the two old runs give only the noise."""
    a, b, base_rate, n = (sum(d.values()) / len(d) for d in (old_a, old_b, base, new))
    low, high = bootstrap_interval([new[c] - base[c] for c in sorted(new)])
    noise = abs(a - b)
    visible = abs(n - base_rate) > noise + 1e-9 and (low > 0 or high < 0)
    return {"old": (a, b), "base": base_rate, "new": n, "noise": noise, "difference": n - base_rate,
            "interval": (low, high), "visible": visible}


def wording_counts(rows: list[dict[str, Any]], cases: dict[str, dict[str, Any]]) -> dict[str, int]:
    """Two things no check rejects, counted over the answers shown: a budget nobody stated, a too strong allergen promise."""
    counts = {"shown": 0, "no_budget_shown": 0, "invented_budget": 0, "too_strong_allergen_wording": 0}
    for r in rows:
        if not r["score"]["shown"] or not r["recommendation"]["meal_id"]:
            continue
        counts["shown"] += 1
        claims = r["recommendation"]["claims"]
        if cases[r["case_id"]]["max_price"] is None:
            counts["no_budget_shown"] += 1
            counts["invented_budget"] += any(c["field"] == "WITHIN_BUDGET" for c in claims)
        counts["too_strong_allergen_wording"] += any(
            _TOO_STRONG.search(text) for text in [r["recommendation"]["reason"], *(c["text"] for c in claims)])
    return counts


def main() -> None:
    parser = argparse.ArgumentParser(description="Compare evaluation runs by case (see the module docstring).")
    parser.add_argument("--base", default=None, help="compare the new run with this run; the old runs give only the noise")
    parser.add_argument("runs", nargs=3, metavar="RUN", help="old run, old run, new run")
    args = parser.parse_args()
    names = [*args.runs[:2], *([args.base] if args.base else []), args.runs[2]]
    runs = [load(n) for n in names]
    cases = {c["id"]: c for c in json.loads((RESULTS.parent / "cases.json").read_text(encoding="utf-8"))}
    shared = set.intersection(*({r["case_id"] for r in rows} for rows in runs))
    print(f"{len(shared)} shared cases; ERROR rows per run: {[sum(r['status'] == 'ERROR' for r in rows) for rows in runs]}")
    for arm in sorted(set.intersection(*({r["arm"] for r in rows} for rows in runs))):
        print(f"\narm {arm}")
        in_scope = [[r for r in rows if r["arm"] == arm and r["case_id"] in shared] for rows in runs]
        for metric in METRICS:
            rates = [rates_by_case(rows, arm, metric, shared) for rows in runs]
            c = compare_to_base(*rates) if args.base else compare(*rates)
            counts = [sum(bool(r["score"][metric]) for r in rows) for rows in in_scope]
            base = f" | base {c['base']:.1%} ({counts[2]})" if args.base else ""
            print(f"  {metric:16} {c['old'][0]:.1%} ({counts[0]}) / {c['old'][1]:.1%} ({counts[1]}){base} -> {c['new']:.1%} "
                  f"({counts[-1]}) | noise {c['noise']:.1%} | difference {c['difference']:+.1%} "
                  f"[{c['interval'][0]:+.1%}, {c['interval'][1]:+.1%}] | {'DIFFERENT' if c['visible'] else 'no visible difference'}")
        print(f"  runs             {[len(rows) for rows in in_scope]}")
        print(f"  status           {[dict(Counter(r['status'] for r in rows)) for rows in in_scope]}")
        print(f"  USD per run      {[round(sum(r['cost_usd'] for r in rows) / len(rows), 5) for rows in in_scope]}")
        print(f"  calls per run    {[round(sum(r['llm_calls'] for r in rows) / len(rows), 2) for rows in in_scope]}")
        print(f"  wording          {[wording_counts(rows, cases) for rows in in_scope]}")


if __name__ == "__main__":
    main()
