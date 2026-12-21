"""The latency measurement (evaluation/run_latency.py), with a scripted fake model: no network, no cost."""

import asyncio

import pytest

from app.spend import SpendTracker
from evaluation import harness as h, run_latency as lat
from tests.test_agent import final_reply
from tests.test_evaluation import CASE, CATALOG, NO_MATCH, NUTRITION, FlakyThenFine, _rate_limit_error

CASES = [CASE["b1"], CASE["h1"], CASE["a1"]]


def test_the_plan_warms_up_alternates_the_arms_and_flips_the_order_every_pair():
    order = lat.plan(CASES, pairs=4)
    assert [(p, arm, c["id"]) for p, arm, c in order] == [
        (-1, "A", "b1"), (-1, "C", "b1"),
        (0, "A", "b1"), (0, "C", "b1"), (1, "C", "h1"), (1, "A", "h1"),
        (2, "A", "a1"), (2, "C", "a1"), (3, "C", "b1"), (3, "A", "b1")]


class AlwaysNoMatch:
    """Answers every call at once with "nothing fits"; enough to drive both arms."""

    def __init__(self):
        self.calls = 0
        self.chat = type("Chat", (), {"completions": type("C", (), {"create": self._create})()})()

    async def _create(self, **kwargs):
        self.calls += 1
        return final_reply(NO_MATCH, prompt=1000, completion=100)

    async def close(self):
        pass


def _measure(inner, order, cap=1.0, clock=None):
    paced = h.PacedClient(inner, tokens_per_minute=10_000_000, base_backoff_s=0.01)
    spend = SpendTracker(cap_usd=cap)
    menu, known = h.render_menu(CATALOG), NUTRITION.source_labels()

    async def run(arm, case):
        if arm == "C":
            return await h.run_agent_arm(paced, case, CATALOG, h.load_slot_options(), NUTRITION, model="gpt-4o-mini",
                                         temperature=0.0, spend=spend, prompt_version="v6")
        return await h.run_baseline_arm("A", paced, case, CATALOG, menu, model="gpt-4o-mini", temperature=0.0, spend=spend,
                                        prompt_version="v1", known_sources=known)

    kwargs = {"clock": clock} if clock else {}
    return asyncio.run(lat.measure(paced, order, run, spend=spend, **kwargs)), paced


def test_runs_go_one_at_a_time_and_each_row_records_its_own_time_and_cost():
    ticks = iter(range(0, 10_000, 5))                         # every clock reading is 5 s after the previous one
    rows, _ = _measure(AlwaysNoMatch(), lat.plan(CASES, pairs=2), clock=lambda: next(ticks))
    assert [(r["pair"], r["arm"]) for r in rows] == [(-1, "A"), (-1, "C"), (0, "A"), (0, "C"), (1, "C"), (1, "A")]
    assert all(r["wall_ms"] == 5000 and r["waited_s"] == 0 and r["status"] == "SUCCESS" for r in rows)
    assert all(r["cost_usd"] == pytest.approx(0.00021) for r in rows)        # 1000 in + 100 out tokens, one call each


def test_a_run_that_backed_off_after_a_429_is_flagged_and_left_out_of_the_numbers():
    rows, paced = _measure(FlakyThenFine(1, _rate_limit_error()), lat.plan(CASES, pairs=1))
    first_counted = next(r for r in rows if r["pair"] == 0)
    warm_up = rows[0]
    assert warm_up["rate_limit_retries"] == 1 and warm_up["waited_s"] > 0 and paced.waited_s == warm_up["waited_s"]
    assert first_counted["waited_s"] == 0
    flagged = [{**r, "pair": 0} for r in rows]                # pretend the waiting run was a counted one
    assert lat.summarize(flagged)["arms"]["A"]["left_out_waited"] == 1


def test_the_paced_client_counts_the_seconds_it_waited_for_the_token_budget(monkeypatch):
    clock = {"now": 0.0}

    async def fake_sleep(seconds):
        clock["now"] += seconds

    monkeypatch.setattr(h.time, "monotonic", lambda: clock["now"])
    monkeypatch.setattr(h.asyncio, "sleep", fake_sleep)
    paced = h.PacedClient(AlwaysNoMatch(), tokens_per_minute=2000)
    message = {"messages": [{"role": "user", "content": "x" * 1500}]}   # estimated at 1100 tokens: two do not fit a minute
    asyncio.run(paced.chat.completions.create(**message))
    assert paced.waited_s == 0
    asyncio.run(paced.chat.completions.create(**message))
    assert paced.waited_s == pytest.approx(60)


def test_reaching_the_spend_cap_stops_the_measurement():
    rows, _ = _measure(AlwaysNoMatch(), lat.plan(CASES, pairs=10), cap=0.0003)
    assert rows[-1]["status"] == "ERROR" and "spend cap" in rows[-1]["error"]
    assert len(rows) < len(lat.plan(CASES, pairs=10))
    assert lat.summarize(rows)["arms"]["A"]["left_out_error"] + lat.summarize(rows)["arms"]["C"]["left_out_error"] <= 1


def _row(arm, ms, pair=0, waited=0.0, status="SUCCESS"):
    return {"pair": pair, "arm": arm, "case_id": "b1", "status": status, "wall_ms": ms, "waited_s": waited,
            "rate_limit_retries": 0, "llm_calls": 1, "cost_usd": 0.0, "error": None}


def test_the_summary_leaves_out_warm_up_waiting_and_failed_runs_and_reports_the_tail():
    rows = [_row("A", 99_000, pair=-1), _row("A", 50_000, waited=2.0), _row("A", 1, status="ERROR")]
    rows += [_row("A", ms) for ms in range(1000, 21_000, 1000)] + [_row("C", 31_000), _row("C", 10_000)]
    a, c = (lat.summarize(rows)["arms"][arm] for arm in ("A", "C"))
    assert (a["runs"], a["counted"], a["left_out_waited"], a["left_out_error"]) == (22, 20, 1, 1)
    assert a["p50_ms"] == 10_500 and a["p95_ms"] == 19_050 and a["max_ms"] == 20_000 and a["over_30s"] == 0
    assert a["p50_ci95_ms"][0] <= a["p50_ms"] <= a["p50_ci95_ms"][1]
    assert a["p95_ci95_ms"][0] <= a["p95_ms"] <= a["p95_ci95_ms"][1]
    assert c["over_30s"] == 1 and lat.summarize(rows)["warm_up_runs"] == 1


def test_the_report_names_what_is_not_measured_and_handles_an_arm_without_counted_runs():
    summary = lat.summarize([_row("A", 2000), _row("C", 1, status="ERROR")])
    text = lat.render(summary, {"stamp": "x", "model": "m", "agent_prompt": "v6", "pairs": 1, "spent_usd": 0.0})
    assert "Not measured: the Java backend, MySQL" in text and "| C | 0 of 1 |" in text and "35 s read timeout" in text


def test_the_default_evaluation_keeps_its_retry_settings():
    from app.config import Settings
    assert Settings(_env_file=None).llm_max_retries == 2           # only the latency script turns the SDK retries off
