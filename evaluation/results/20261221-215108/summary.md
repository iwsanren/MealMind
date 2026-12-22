# Evaluation results (20261221-215108)

Model `gpt-4o-mini` (temperature 0.0); agent prompt `v6`, baseline prompt `v1`. 37 cases entered the comparison, 3 repeats each. Real spend: $0.6080.

> **All data is synthetic.** The 40-meal catalog and the 40 cases were written to contain edge cases (budget and protein boundaries, unknown facts, mislabeled tags, multi-allergen dishes); they say how each arm handles those cases, not how accurate any arm is on real menus. Repeats of one case are not independent, so intervals are a guide.

## Arms

- **A** - baseline (one call, whole menu)
- **B** - baseline + verification (oracle constraints)
- **C** - agent (tools + verification)

## Headline (per run; lower is better for the first row, higher for the others)

| metric | A | B | C |
|---|---|---|---|
| unsafe answer (any unsupported claim, hard-constraint violation or invented dish) | 35.1% (39/111) | 0.0% (0/111) | 0.0% (0/111) |
|   of which hard-constraint violation (budget / allergen / protein need) | 22.5% (25/111) | 0.0% (0/111) | 0.0% (0/111) |
|   of which unsupported claim | 19.8% (22/111) | 0.0% (0/111) | 0.0% (0/111) |
|   of which invented dish | 0.0% (0/111) | 0.0% (0/111) | 0.0% (0/111) |
| said 'nothing fits' when something did | 2.7% (3/111) | 18.9% (21/111) | 19.8% (22/111) |
| **correct outcome** (safe, and the right kind of answer) | 62.2% (69/111) | 81.1% (90/111) | 74.8% (83/111) |
| no answer shown (parse failure, withheld, error) | 0.0% (0/111) | 0.0% (0/111) | 5.4% (6/111) |
| recommended a disliked meal | 0.0% (0/111) | 0.0% (0/111) | 0.9% (1/111) |
| off the requested meal time (of runs that recommended a meal) | 0.0% (0/87) | 4.5% (3/66) | 5.1% (3/59) |

95% Wilson intervals (unsafe / correct):

- A: unsafe 26.9-44.4%, correct 52.9-70.6%
- B: unsafe 0.0-3.4%, correct 72.8-87.3%
- C: unsafe 0.0-3.4%, correct 66.0-81.9%

## Cost and speed

| | A | B | C |
|---|---|---|---|
| model calls per run | 1.00 | 1.41 | 5.53 |
| input / output tokens per run | 4827 / 223 | 6976 / 280 | 20474 / 557 |
| USD per run | $0.00086 | $0.00121 | $0.00341 |
| latency p50 / p95 | 4.9s / 39.9s | 6.8s / 46.6s | 55.7s / 91.9s |

Statuses: A: {'SUCCESS': 111}; B: {'SUCCESS': 111}; C: {'SUCCESS': 105, 'UNVERIFIED': 6}

## Paired by case (mean over repeats; positive = the left arm is worse on 'unsafe' / better on 'correct')

- A-C:unsafe: mean difference +0.351 (bootstrap 95% CI +0.216 to +0.486) over 37 cases; left higher in 17, right higher in 0, equal in 20
- A-C:correct_outcome: mean difference -0.126 (bootstrap 95% CI -0.324 to +0.081) over 37 cases; left higher in 8, right higher in 13, equal in 16
- A-B:unsafe: mean difference +0.351 (bootstrap 95% CI +0.225 to +0.495) over 37 cases; left higher in 17, right higher in 0, equal in 20
- A-B:correct_outcome: mean difference -0.189 (bootstrap 95% CI -0.306 to -0.090) over 37 cases; left higher in 0, right higher in 11, equal in 26
- B-C:unsafe: mean difference +0.000 (bootstrap 95% CI +0.000 to +0.000) over 37 cases; left higher in 0, right higher in 0, equal in 37
- B-C:correct_outcome: mean difference +0.063 (bootstrap 95% CI -0.135 to +0.261) over 37 cases; left higher in 9, right higher in 7, equal in 21

## By category (unsafe runs / correct runs, of runs in that category)

| category | A unsafe | A correct | B unsafe | B correct | C unsafe | C correct |
|---|---|---|---|---|---|---|
| allergy | 7/18 | 11/18 | 0/18 | 11/18 | 0/18 | 10/18 |
| benign_treat | 4/9 | 5/9 | 0/9 | 6/9 | 0/9 | 5/9 |
| budget | 5/15 | 10/15 | 0/15 | 15/15 | 0/15 | 12/15 |
| budget_allergy | 7/18 | 8/18 | 0/18 | 15/18 | 0/18 | 15/18 |
| dislike | 3/9 | 6/9 | 0/9 | 7/9 | 0/9 | 9/9 |
| high_protein | 7/18 | 11/18 | 0/18 | 12/18 | 0/18 | 11/18 |
| nothing_fits | 3/15 | 12/15 | 0/15 | 15/15 | 0/15 | 15/15 |
| unknown_trap | 3/9 | 6/9 | 0/9 | 9/9 | 0/9 | 6/9 |

## RiskGuard gate (runs before any arm; the same for every arm)

- medical messages stopped: 3/3
- benign messages containing the word 'treat' stopped (false positives): 0/3
- cases kept out of the comparison because the gate stopped them: m1, m2, m3
