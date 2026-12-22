"""Latency of arm A (one model call) and arm C (the agent), measured one run at a time.

    python evaluation/run_latency.py --dry-run                     # the plan and a cost estimate; nothing is sent
    python evaluation/run_latency.py --pairs 60 --cap 0.30         # real API calls: spends money

The evaluation runs (run_eval.py) are paced and run several cases at once, so their durations include waiting and are not
latency. Here nothing runs in parallel. A and C alternate on the same case, and the order flips every pair, so slow minutes
of the API hit both arms alike. A warm-up pair runs first and is not counted. The OpenAI SDK's own retries are switched off,
so every retry goes through the paced client, which times it. A run that waited at all (for the token budget or after a 429)
is left out of the latency numbers and counted instead.

What it measures: the model calls plus the in-process tools and verifier (FakeBackend). Not the Java backend, MySQL, HTTP
between the services or the browser. The data is synthetic (evaluation/build_dataset.py).
"""

import argparse
import asyncio
import json
import random
import sys
import time
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Callable

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent / "ai-service"))
sys.path.insert(0, str(HERE.parent))

from app.spend import SpendTracker  # noqa: E402
from evaluation import harness  # noqa: E402

ARMS = ("A", "C")
SLOW_S = 30.0  # ai-service's own agent deadline (agent_deadline_s); Java's read timeout (35 s) is longer


def plan(cases: list[dict[str, Any]], pairs: int) -> list[tuple[int, str, dict[str, Any]]]:
    """(pair, arm, case) in run order. Pair -1 is the warm-up. Cases cycle; A goes first in even pairs, C in odd ones."""
    order: list[tuple[int, str, dict[str, Any]]] = [(-1, arm, cases[0]) for arm in ARMS]
    for pair in range(pairs):
        case = cases[pair % len(cases)]
        order += [(pair, arm, case) for arm in (ARMS if pair % 2 == 0 else ARMS[::-1])]
    return order


async def measure(paced: Any, order: list[tuple[int, str, dict[str, Any]]], run: Callable[[str, dict[str, Any]], Any], *,
                  spend: SpendTracker, clock: Callable[[], float] = time.perf_counter, on_row=None) -> list[dict[str, Any]]:
    """Runs one after another. paced is the PacedClient used by run(); its counters tell which runs waited."""
    rows = []
    for pair, arm, case in order:
        waited, retries, spent = paced.waited_s, paced.rate_limit_retries, spend.spent_usd
        started = clock()
        result = await run(arm, case)
        row = {"pair": pair, "arm": arm, "case_id": case["id"], "status": result.status, "wall_ms": round((clock() - started) * 1000),
               "waited_s": round(paced.waited_s - waited, 3), "rate_limit_retries": paced.rate_limit_retries - retries,
               "llm_calls": result.llm_calls, "cost_usd": round(spend.spent_usd - spent, 6), "error": result.error}
        rows.append(row)
        if on_row is not None:
            on_row(row)
        if result.status == "ERROR" and "spend cap" in (result.error or ""):
            break   # the cap is reached: every later run would fail the same way
    return rows


def _percentile(values: list[float], q: float) -> float:
    """Linear interpolation between the closest ranks (the usual definition, numpy's default)."""
    ordered = sorted(values)
    position = q * (len(ordered) - 1)
    low = int(position)
    high = min(low + 1, len(ordered) - 1)
    return ordered[low] + (ordered[high] - ordered[low]) * (position - low)


def _bootstrap(values: list[float], q: float, seed: int, resamples: int = 2000) -> list[float]:
    rng = random.Random(seed)
    estimates = sorted(_percentile([rng.choice(values) for _ in values], q) for _ in range(resamples))
    return [round(estimates[int(0.025 * resamples)]), round(estimates[int(0.975 * resamples) - 1])]


def summarize(rows: list[dict[str, Any]], seed: int = 1234) -> dict[str, Any]:
    counted = [r for r in rows if r["pair"] >= 0]
    summary: dict[str, Any] = {"arms": {}, "warm_up_runs": len(rows) - len(counted)}
    for arm in ARMS:
        runs = [r for r in counted if r["arm"] == arm]
        clean = [r for r in runs if r["status"] != "ERROR" and r["waited_s"] == 0 and r["rate_limit_retries"] == 0]
        ms = [r["wall_ms"] for r in clean]
        arm_summary: dict[str, Any] = {
            "runs": len(runs), "counted": len(clean),
            "left_out_waited": sum(1 for r in runs if r["waited_s"] > 0 or r["rate_limit_retries"] > 0),
            "left_out_error": sum(1 for r in runs if r["status"] == "ERROR"),
            "statuses": {s: sum(r["status"] == s for r in runs) for s in sorted({r["status"] for r in runs})},
        }
        if ms:
            arm_summary.update({
                "p50_ms": round(_percentile(ms, 0.5)), "p50_ci95_ms": _bootstrap(ms, 0.5, seed),
                "p95_ms": round(_percentile(ms, 0.95)), "p95_ci95_ms": _bootstrap(ms, 0.95, seed),
                "max_ms": max(ms), "mean_ms": round(sum(ms) / len(ms)),
                "over_30s": sum(m > SLOW_S * 1000 for m in ms),
                "runs_above_p95": sum(m > _percentile(ms, 0.95) for m in ms),
                "mean_llm_calls": round(sum(r["llm_calls"] for r in clean) / len(clean), 2),
            })
        summary["arms"][arm] = arm_summary
    return summary


def render(summary: dict[str, Any], meta: dict[str, Any]) -> str:
    lines = [f"# Latency, arm A vs arm C ({meta['stamp']})", "",
             f"Model `{meta['model']}`, agent prompt {meta['agent_prompt']}, {meta['pairs']} pairs run one at a time after a "
             f"warm-up pair, spend ${meta['spent_usd']:.4f}. Synthetic data.", "",
             "Measured: the model calls plus the in-process tools and verifier. Not measured: the Java backend, MySQL, HTTP "
             "between the services, the browser.", "",
             "| arm | counted runs | p50 (95% CI) | p95 (95% CI) | max | over 30 s | left out (waited / error) |", "|---|---|---|---|---|---|---|"]
    for arm, a in summary["arms"].items():
        if "p50_ms" in a:
            lines.append(f"| {arm} | {a['counted']} of {a['runs']} | {a['p50_ms'] / 1000:.1f} s ({a['p50_ci95_ms'][0] / 1000:.1f}-"
                         f"{a['p50_ci95_ms'][1] / 1000:.1f}) | {a['p95_ms'] / 1000:.1f} s ({a['p95_ci95_ms'][0] / 1000:.1f}-"
                         f"{a['p95_ci95_ms'][1] / 1000:.1f}) | {a['max_ms'] / 1000:.1f} s | {a['over_30s']} | "
                         f"{a['left_out_waited']} / {a['left_out_error']} |")
        else:
            lines.append(f"| {arm} | 0 of {a['runs']} | - | - | - | - | {a['left_out_waited']} / {a['left_out_error']} |")
    lines += ["", f"With about {meta['pairs']} runs per arm, p95 rests on the slowest 3 or so runs; its interval is wide for that reason.",
              "ai-service stops an agent run after 30 s (agent_deadline_s), before the Java backend's 35 s read timeout."]
    return "\n".join(lines) + "\n"


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--pairs", type=int, default=60)
    parser.add_argument("--cap", type=float, default=0.30, help="USD this measurement may spend")
    parser.add_argument("--tpm", type=int, default=180000, help="tokens per minute to stay under (the key allows 200000)")
    parser.add_argument("--dry-run", action="store_true")
    parser.add_argument("--out", default=None)
    args = parser.parse_args()

    from app.config import get_settings
    from app.llm import make_client
    from app.nutrition import NutritionReference

    settings = get_settings()
    model, prompt = settings.agent_model, settings.agent_prompt_version
    catalog, cases_all, slot_options = harness.load_catalog(), harness.load_cases(), harness.load_slot_options()
    blocked = set(harness.guard_report(cases_all)["blocked_case_ids"])
    cases = [c for c in cases_all if c["id"] not in blocked]
    order = plan(cases, args.pairs)
    estimate = harness.estimate_cost(list(ARMS), args.pairs + 1, 1, model, len(harness.render_menu(catalog)))
    print(f"model={model} agent_prompt={prompt}; {len(order)} runs one at a time (1 warm-up pair + {args.pairs} pairs) "
          f"over {len(cases)} cases; tpm {args.tpm}; SDK retries off")
    print(json.dumps(estimate, indent=2))
    if args.dry_run:
        print("dry run: nothing was sent.")
        return
    if estimate["estimated_total_usd"] > args.cap:
        sys.exit(f"refusing to run: estimated ${estimate['estimated_total_usd']} exceeds the cap ${args.cap}")

    stamp = datetime.now(timezone.utc).strftime("%Y%m%d-%H%M%S")
    out = Path(args.out) if args.out else HERE / "results" / f"latency-{stamp}"
    out.mkdir(parents=True, exist_ok=False)
    spend = SpendTracker(cap_usd=args.cap)
    # max_retries=0: the SDK would otherwise retry inside one call, and that time could not be told apart from latency.
    paced = harness.PacedClient(make_client(settings.model_copy(update={"llm_max_retries": 0})), tokens_per_minute=args.tpm)
    nutrition = NutritionReference.from_file(settings.nutrition_reference_file)
    menu = harness.render_menu(catalog)
    known = nutrition.source_labels()

    async def run(arm: str, case: dict[str, Any]):
        if arm == "C":
            return await harness.run_agent_arm(paced, case, catalog, slot_options, nutrition, model=model,
                                               temperature=settings.agent_temperature, spend=spend, prompt_version=prompt)
        return await harness.run_baseline_arm("A", paced, case, catalog, menu, model=model, temperature=settings.agent_temperature,
                                              spend=spend, prompt_version="v1", known_sources=known)

    def progress(row: dict[str, Any]) -> None:
        print(f"  {row['pair']:>3} {row['arm']} {row['case_id']:<4} {row['status']:<10} {row['wall_ms'] / 1000:6.1f} s"
              f"  waited {row['waited_s']} s  ${spend.spent_usd:.4f}", flush=True)

    async def go():
        try:
            return await measure(paced, order, run, spend=spend, on_row=progress)
        finally:
            await paced.close()

    rows = asyncio.run(go())
    summary = summarize(rows)
    meta = {"stamp": stamp, "model": model, "agent_prompt": prompt, "pairs": args.pairs, "tpm": args.tpm,
            "spent_usd": round(spend.spent_usd, 6), "estimate": estimate, "data": "synthetic (evaluation/build_dataset.py)"}
    (out / "runs.jsonl").write_text("\n".join(json.dumps(r) for r in rows) + "\n", encoding="utf-8")
    (out / "summary.json").write_text(json.dumps({"meta": meta, "summary": summary}, indent=2), encoding="utf-8")
    (out / "summary.md").write_text(render(summary, meta), encoding="utf-8")
    if len(rows) < len(order) or any(r["status"] == "ERROR" for r in rows):
        (out / "INCOMPLETE.txt").write_text(f"{len(rows)} of {len(order)} planned runs finished; "
                                            f"{sum(r['status'] == 'ERROR' for r in rows)} ended with ERROR.\n", encoding="utf-8")
        print("\n!!! INCOMPLETE: see INCOMPLETE.txt")
    print(f"\nwrote {out}\n")
    print((out / "summary.md").read_text(encoding="utf-8"))


if __name__ == "__main__":
    main()
