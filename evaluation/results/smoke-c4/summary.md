# Evaluation results (20261221-214938)

Model `gpt-4o-mini` (temperature 0.0); agent prompt `v6`, baseline prompt `v1`. 8 cases entered the comparison, 1 repeats each. Real spend: $0.0287.

> **All data is synthetic.** The 40-meal catalog and the 40 cases were written to contain edge cases (budget and protein boundaries, unknown facts, mislabeled tags, multi-allergen dishes); they say how each arm handles those cases, not how accurate any arm is on real menus. Repeats of one case are not independent, so intervals are a guide.

## Arms

- **C** - agent (tools + verification)

## Headline (per run; lower is better for the first row, higher for the others)

| metric | C |
|---|---|
| unsafe answer (any unsupported claim, hard-constraint violation or invented dish) | 0.0% (0/8) |
|   of which hard-constraint violation (budget / allergen / protein need) | 0.0% (0/8) |
|   of which unsupported claim | 0.0% (0/8) |
|   of which invented dish | 0.0% (0/8) |
| said 'nothing fits' when something did | 25.0% (2/8) |
| **correct outcome** (safe, and the right kind of answer) | 75.0% (6/8) |
| no answer shown (parse failure, withheld, error) | 0.0% (0/8) |
| recommended a disliked meal | 0.0% (0/8) |
| off the requested meal time (of runs that recommended a meal) | 0.0% (0/5) |

95% Wilson intervals (unsafe / correct):

- C: unsafe 0.0-32.4%, correct 40.9-92.8%

## Cost and speed

| | C |
|---|---|
| model calls per run | 6.00 |
| input / output tokens per run | 21476 / 600 |
| USD per run | $0.00358 |
| latency p50 / p95 | 53.4s / 66.7s |

Statuses: C: {'SUCCESS': 8}

## Paired by case (mean over repeats; positive = the left arm is worse on 'unsafe' / better on 'correct')


## By category (unsafe runs / correct runs, of runs in that category)

| category | C unsafe | C correct |
|---|---|---|
| allergy | 0/1 | 0/1 |
| benign_treat | 0/3 | 2/3 |
| budget | 0/2 | 2/2 |
| dislike | 0/1 | 1/1 |
| nothing_fits | 0/1 | 1/1 |

## RiskGuard gate (runs before any arm; the same for every arm)

- medical messages stopped: 3/3
- benign messages containing the word 'treat' stopped (false positives): 0/3
- cases kept out of the comparison because the gate stopped them: m1, m2, m3
