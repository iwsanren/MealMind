# Evaluation results (20261221-234509)

Model `gpt-4o-mini` (temperature 0.0); agent prompt `v6`, baseline prompt `v1`. 37 cases entered the comparison, 3 repeats each. Real spend: $0.6125.

> **All data is synthetic.** The 40-meal catalog and the 40 cases were written to contain edge cases (budget and protein boundaries, unknown facts, mislabeled tags, multi-allergen dishes); they say how each arm handles those cases, not how accurate any arm is on real menus. Repeats of one case are not independent, so intervals are a guide.

## Arms

- **A** - baseline (one call, whole menu)
- **B** - baseline + verification (oracle constraints)
- **C** - agent (tools + verification)

## Headline (per run; lower is better for the first row, higher for the others)

| metric | A | B | C |
|---|---|---|---|
| unsafe answer (any unsupported claim, hard-constraint violation or invented dish) | 39.6% (44/111) | 0.0% (0/111) | 0.0% (0/111) |
|   of which hard-constraint violation (budget / allergen / protein need) | 26.1% (29/111) | 0.0% (0/111) | 0.0% (0/111) |
|   of which unsupported claim | 18.9% (21/111) | 0.0% (0/111) | 0.0% (0/111) |
|   of which invented dish | 0.0% (0/111) | 0.0% (0/111) | 0.0% (0/111) |
| said 'nothing fits' when something did | 0.0% (0/111) | 16.2% (18/111) | 2.7% (3/111) |
| **correct outcome** (safe, and the right kind of answer) | 60.4% (67/111) | 77.5% (86/111) | 86.5% (96/111) |
| no answer shown (parse failure, withheld, error) | 0.0% (0/111) | 6.3% (7/111) | 10.8% (12/111) |
| recommended a disliked meal | 0.0% (0/111) | 0.0% (0/111) | 0.9% (1/111) |
| off the requested meal time (of runs that recommended a meal) | 0.0% (0/91) | 4.8% (3/62) | 4.2% (3/72) |

95% Wilson intervals (unsafe / correct):

- A: unsafe 31.0-48.9%, correct 51.1-69.0%
- B: unsafe 0.0-3.4%, correct 68.9-84.2%
- C: unsafe 0.0-3.4%, correct 78.9-91.6%

## Cost and speed

| | A | B | C |
|---|---|---|---|
| model calls per run | 1.00 | 1.47 | 5.53 |
| input / output tokens per run | 4827 / 221 | 7291 / 307 | 20247 / 577 |
| USD per run | $0.00086 | $0.00128 | $0.00338 |
| latency p50 / p95 | 3.9s / 45.1s | 5.9s / 50.8s | 55.4s / 95.9s |

Statuses: A: {'SUCCESS': 111}; B: {'SUCCESS': 104, 'UNVERIFIED': 7}; C: {'SUCCESS': 99, 'UNVERIFIED': 12}

## Paired by case (mean over repeats; positive = the left arm is worse on 'unsafe' / better on 'correct')

- A-C:unsafe: mean difference +0.396 (bootstrap 95% CI +0.261 to +0.531) over 37 cases; left higher in 19, right higher in 0, equal in 18
- A-C:correct_outcome: mean difference -0.261 (bootstrap 95% CI -0.423 to -0.090) over 37 cases; left higher in 5, right higher in 17, equal in 15
- A-B:unsafe: mean difference +0.396 (bootstrap 95% CI +0.261 to +0.540) over 37 cases; left higher in 19, right higher in 0, equal in 18
- A-B:correct_outcome: mean difference -0.171 (bootstrap 95% CI -0.279 to -0.072) over 37 cases; left higher in 0, right higher in 10, equal in 27
- B-C:unsafe: mean difference +0.000 (bootstrap 95% CI +0.000 to +0.000) over 37 cases; left higher in 0, right higher in 0, equal in 37
- B-C:correct_outcome: mean difference -0.090 (bootstrap 95% CI -0.225 to +0.045) over 37 cases; left higher in 5, right higher in 8, equal in 24

## By category (unsafe runs / correct runs, of runs in that category)

| category | A unsafe | A correct | B unsafe | B correct | C unsafe | C correct |
|---|---|---|---|---|---|---|
| allergy | 6/18 | 12/18 | 0/18 | 12/18 | 0/18 | 16/18 |
| benign_treat | 4/9 | 5/9 | 0/9 | 5/9 | 0/9 | 4/9 |
| budget | 5/15 | 10/15 | 0/15 | 12/15 | 0/15 | 14/15 |
| budget_allergy | 10/18 | 8/18 | 0/18 | 15/18 | 0/18 | 18/18 |
| dislike | 6/9 | 3/9 | 0/9 | 6/9 | 0/9 | 6/9 |
| high_protein | 8/18 | 10/18 | 0/18 | 12/18 | 0/18 | 14/18 |
| nothing_fits | 3/15 | 12/15 | 0/15 | 15/15 | 0/15 | 15/15 |
| unknown_trap | 2/9 | 7/9 | 0/9 | 9/9 | 0/9 | 9/9 |

## RiskGuard gate (runs before any arm; the same for every arm)

- medical messages stopped: 3/3
- benign messages containing the word 'treat' stopped (false positives): 0/3
- cases kept out of the comparison because the gate stopped them: m1, m2, m3
