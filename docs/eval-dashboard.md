# Evaluations page: comparing two runs

The page (`/admin/evaluations`) needs no login. It only reads files; it never starts an evaluation. All data is synthetic.

## What it shows

| Part | Where the numbers come from |
|---|---|
| Rates, counts, cost and model calls of both runs | Java, from `runs.jsonl` of both runs, on the shared cases only |
| "Better / worse, beyond the noise", the interval and the noise | Only from a file saved by `compare_runs.py --json` |
| Cases that are not compared | Listed by name: only in one run, or missing in the runs that give the noise |
| Cases behind a number | Java: which repeats failed in each run. A click opens the answers of both runs |
| Latency | Only from `results/latency-*`, in its own block |

The selection is in the URL: `?base=<run>&run=<run>&arm=C&metric=false_no_match`.

## Who says "better"

Two runs of the same version differ too. So a difference is called better or worse only if the noise test says so (the `--base`
rule, [eval-notes.md](eval-notes.md) section 14). Java does not repeat that test: its bootstrap depends on Python's random numbers,
and a second implementation could disagree with the first one.

The status of the pair is one of:

| Status | Meaning |
|---|---|
| `TESTED` | A saved test exists and its counts, rates and numbers of runs equal the ones Java computed |
| `NOT_TESTED` | No saved test for this pair in this order. The page shows the numbers and says "Not tested against noise" |
| `MISMATCH` | A saved test exists, but its numbers are different. It is not used, and the backend logs a warning |

The numbers of the page and of the script are kept equal in three places: a Python test recomputes every saved file, a Java test
compares its own numbers with the saved files, and the running backend makes the same check on every request.

With a saved test, the compared cases are the ones of that test. Example: `20261221-215108` and `20261221-234509` both have 37
cases, but the runs that give the noise have 34, so 34 are compared and 3 are listed.

## Add a comparison (free, no API calls)

From the project root:

```bash
ai-service/.venv/Scripts/python evaluation/compare_runs.py --json --base BASE NOISE1 NOISE2 NEW
```

This prints the usual text and writes `evaluation/results/comparisons/BASE_NEW.json`. NOISE1 and NOISE2 must be two runs of one
version. Today that is `20261005-171415` and `20261221-155952`.

`20261221-155952` is both a noise run and the base of two saved comparisons. The rule of section 8 (against the mean of both old
runs) can give another answer: for arm B, "correct outcome", `155952 -> 215108`, section 8 says different and `--base` says no
visible difference. The page shows the `--base` answer.

## Why the runs have no latency

`run_eval.py` slows itself down to stay under the API rate limit and runs several cases at once, so its durations include
waiting. This is true for every full run, not only `20261005-171415`. `run_latency.py` runs one case at a time and leaves out every
run that waited. Its result describes the code of its own date, so it is not attached to any run.

## Endpoints (public, read-only)

- `GET /api/v1/evaluations/compare?base=&run=`: 400 for a malformed id or the same run twice, 404 for an unknown run
- `GET /api/v1/evaluations/latency`: complete measurements, newest first

## Debugging

- No verdict: read the status on the page. For `MISMATCH`, run the script again with `--json` and look at the diff.
- A run is missing in the dropdown: its folder has an `INCOMPLETE.txt`, or `summary.json` cannot be read (see the backend log).
- In Docker the backend sees `evaluation/results` as a read-only folder; new files appear without a restart.
