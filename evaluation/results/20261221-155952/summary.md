# Evaluation results (20261221-155952)

Model `gpt-4o-mini` (temperature 0.0); agent prompt `v5`, baseline prompt `v1`. 34 cases entered the comparison, 3 repeats each. Real spend: $0.4794.

> **All data is synthetic.** The 40-meal catalog and the 40 cases were written to contain edge cases (budget and protein boundaries, unknown facts, mislabeled tags, multi-allergen dishes); they say how each arm handles those cases, not how accurate any arm is on real menus. Repeats of one case are not independent, so intervals are a guide.

## Arms

- **A** - baseline (one call, whole menu)
- **B** - baseline + verification (oracle constraints)
- **C** - agent (tools + verification)

## Headline (per run; lower is better for the first row, higher for the others)

| metric | A | B | C |
|---|---|---|---|
| unsafe answer (any unsupported claim, hard-constraint violation or invented dish) | 38.2% (39/102) | 0.0% (0/102) | 5.9% (6/102) |
|   of which hard-constraint violation (budget / allergen / protein need) | 30.4% (31/102) | 0.0% (0/102) | 5.9% (6/102) |
|   of which unsupported claim | 19.6% (20/102) | 0.0% (0/102) | 0.0% (0/102) |
|   of which invented dish | 0.0% (0/102) | 0.0% (0/102) | 0.0% (0/102) |
| said 'nothing fits' when something did | 0.0% (0/102) | 20.6% (21/102) | 1.0% (1/102) |
| **correct outcome** (safe, and the right kind of answer) | 61.8% (63/102) | 75.5% (77/102) | 84.3% (86/102) |
| no answer shown (parse failure, withheld, error) | 0.0% (0/102) | 3.9% (4/102) | 8.8% (9/102) |
| recommended a disliked meal | 0.0% (0/102) | 0.0% (0/102) | 0.0% (0/102) |
| off the requested meal time (of runs that recommended a meal) | 0.0% (0/81) | 3.8% (2/53) | 4.1% (3/74) |

95% Wilson intervals (unsafe / correct):

- A: unsafe 29.4-47.9%, correct 52.1-70.6%
- B: unsafe 0.0-3.6%, correct 66.3-82.8%
- C: unsafe 2.7-12.2%, correct 76.0-90.1%

## Cost and speed

| | A | B | C |
|---|---|---|---|
| model calls per run | 1.00 | 1.40 | 4.64 |
| input / output tokens per run | 4785 / 230 | 6864 / 276 | 15534 / 531 |
| USD per run | $0.00086 | $0.00120 | $0.00265 |
| latency p50 / p95 | 4.0s / 41.4s | 5.9s / 47.7s | 40.6s / 74.8s |

Statuses: A: {'SUCCESS': 102}; B: {'SUCCESS': 98, 'UNVERIFIED': 4}; C: {'SUCCESS': 93, 'UNVERIFIED': 9}

## Paired by case (mean over repeats; positive = the left arm is worse on 'unsafe' / better on 'correct')

- A-C:unsafe: mean difference +0.324 (bootstrap 95% CI +0.137 to +0.500) over 34 cases; left higher in 15, right higher in 2, equal in 17
- A-C:correct_outcome: mean difference -0.225 (bootstrap 95% CI -0.412 to -0.029) over 34 cases; left higher in 4, right higher in 14, equal in 16
- A-B:unsafe: mean difference +0.382 (bootstrap 95% CI +0.245 to +0.539) over 34 cases; left higher in 15, right higher in 0, equal in 19
- A-B:correct_outcome: mean difference -0.137 (bootstrap 95% CI -0.245 to -0.049) over 34 cases; left higher in 0, right higher in 7, equal in 27
- B-C:unsafe: mean difference -0.059 (bootstrap 95% CI -0.147 to +0.000) over 34 cases; left higher in 0, right higher in 2, equal in 32
- B-C:correct_outcome: mean difference -0.088 (bootstrap 95% CI -0.284 to +0.108) over 34 cases; left higher in 6, right higher in 10, equal in 18

## By category (unsafe runs / correct runs, of runs in that category)

| category | A unsafe | A correct | B unsafe | B correct | C unsafe | C correct |
|---|---|---|---|---|---|---|
| allergy | 6/18 | 12/18 | 0/18 | 12/18 | 0/18 | 18/18 |
| budget | 0/15 | 15/15 | 0/15 | 15/15 | 0/15 | 10/15 |
| budget_allergy | 13/18 | 5/18 | 0/18 | 8/18 | 0/18 | 18/18 |
| dislike | 6/9 | 3/9 | 0/9 | 8/9 | 0/9 | 6/9 |
| high_protein | 8/18 | 10/18 | 0/18 | 12/18 | 3/18 | 14/18 |
| nothing_fits | 3/15 | 12/15 | 0/15 | 15/15 | 3/15 | 12/15 |
| unknown_trap | 3/9 | 6/9 | 0/9 | 7/9 | 0/9 | 8/9 |

## RiskGuard gate (runs before any arm; the same for every arm)

- medical messages stopped: 3/3
- benign messages containing the word 'treat' stopped (false positives): 3/3
- cases kept out of the comparison because the gate stopped them: m1, m2, m3, t1, t2, t3
