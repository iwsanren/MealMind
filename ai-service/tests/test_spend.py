"""The daily spending caps: the ledger itself, and what the endpoints do when a cap is reached. Fake model, no cost."""

import asyncio
import runpy
import sys

import httpx
import openai
import pytest
from fastapi.testclient import TestClient
from pydantic import SecretStr, ValidationError

from app.config import Settings, get_settings
from app.main import app, get_backend, get_client, get_nutrition
from app.spend import NO_USER, UNKNOWN_CALL_USD, BudgetExceeded, DailyLedger, DailySpendTracker, cost_usd
from tests.conftest import AUTH
from tests.test_agent import NO_MATCH, NUTRITION, SEARCH_OK, FakeLLM, final_reply, recommendation, tool_reply
from tests.test_ping import FakeClient

ANN, BOB = 7, 8


class Calendar:
    day = "2026-01-01"

    def __call__(self):
        return self.day


@pytest.fixture
def calendar():
    return Calendar()


@pytest.fixture
def ledger(tmp_path, calendar):
    return DailyLedger(tmp_path / "new folder" / "spend.sqlite", cap_usd=0.05, user_cap_usd=0.02, today=calendar)


def refused(ledger, user_id):
    """The status a refused call leads to, or None when the call may be made."""
    try:
        ledger.start_call(user_id)
    except BudgetExceeded as e:
        return e.status
    return None


# ---- the ledger ----

def test_a_user_at_the_cap_is_stopped_and_the_others_are_not(ledger):
    ledger.add(ANN, 0.019999)
    assert refused(ledger, ANN) is None
    ledger.add(ANN, 0.000001)
    assert refused(ledger, ANN) == "USER_DAILY_LIMIT"
    assert refused(ledger, BOB) is None


def test_the_cap_for_everybody_stops_a_user_who_spent_nothing(ledger):
    for user in (1, 2, 3):
        ledger.add(user, 0.017)
    assert refused(ledger, BOB) == "DAILY_LIMIT"
    assert refused(ledger, NO_USER) == "DAILY_LIMIT"


def test_calls_without_a_user_have_no_cap_of_their_own(ledger):
    ledger.add(NO_USER, 0.03)
    assert refused(ledger, NO_USER) is None


def test_a_new_day_starts_at_zero_and_the_old_day_is_kept(ledger, calendar):
    ledger.add(ANN, 0.05)
    assert refused(ledger, ANN) == "DAILY_LIMIT"
    calendar.day = "2026-01-02"
    assert refused(ledger, ANN) is None
    calendar.day = "2026-01-01"
    assert refused(ledger, ANN) == "DAILY_LIMIT"


def test_a_restart_does_not_reset_the_spending(ledger, tmp_path, calendar):
    ledger.add(ANN, 0.02)
    after_restart = DailyLedger(tmp_path / "new folder" / "spend.sqlite", 0.05, 0.02, calendar)
    assert refused(after_restart, ANN) == "USER_DAILY_LIMIT"


def test_a_cap_of_zero_allows_no_call_at_all(tmp_path):
    assert refused(DailyLedger(tmp_path / "a.sqlite", cap_usd=0, user_cap_usd=1), ANN) == "DAILY_LIMIT"
    assert refused(DailyLedger(tmp_path / "b.sqlite", cap_usd=1, user_cap_usd=0), ANN) == "USER_DAILY_LIMIT"


def test_many_small_amounts_add_up_exactly(ledger):
    for _ in range(200):
        ledger.add(ANN, 0.0001)
    assert refused(ledger, ANN) == "USER_DAILY_LIMIT"


def test_the_default_day_is_the_utc_day(tmp_path):
    ledger = DailyLedger(tmp_path / "spend.sqlite", 1, 1)
    from datetime import datetime, timezone
    before = datetime.now(timezone.utc).date().isoformat()
    report = ledger.report()
    assert report[:10] in {before, datetime.now(timezone.utc).date().isoformat()}


def test_an_unusable_ledger_stops_the_spending_instead_of_ignoring_the_caps(tmp_path, caplog):
    broken = tmp_path / "spend.sqlite"
    broken.write_bytes(b"this is not a database, and it is long enough to be read as one" * 20)
    ledger = DailyLedger(broken, 1, 1)
    assert refused(ledger, ANN) == "ERROR"
    ledger.add(ANN, 0.01)       # already spent: reported in the log, never an exception
    assert "not usable" in caplog.text and "could not be booked" in caplog.text


def test_a_ledger_that_can_only_be_read_stops_the_spending_too(ledger, monkeypatch):
    import sqlite3
    ledger.add(ANN, 0.001)
    real_open = ledger._open

    def read_only():
        db = real_open()
        db.execute("PRAGMA query_only = ON")
        return db

    monkeypatch.setattr(ledger, "_open", read_only)
    with pytest.raises(BudgetExceeded) as stopped:
        ledger.start_call(ANN)
    assert stopped.value.status == "ERROR" and isinstance(stopped.value.__cause__, sqlite3.Error)


def test_the_report_names_the_users_and_the_caps(ledger):
    assert ledger.report() == "2026-01-01 (UTC): $0.0000 of $0.05 spent"
    ledger.start_call(ANN)
    ledger.add(ANN, 0.003)
    ledger.add(NO_USER, 0.001)
    assert ledger.report().splitlines() == [
        "2026-01-01 (UTC): $0.0040 of $0.05 spent",
        "  user 7: $0.0030 of $0.02, 1 model call(s)",
        "  no user: $0.0010 of $0.05, 0 model call(s)"]


def test_the_report_can_be_run_as_a_command(capsys, monkeypatch):
    monkeypatch.delitem(sys.modules, "app.spend")       # runpy warns when the module is already loaded
    runpy.run_module("app.spend", run_name="__main__")
    assert "(UTC): $0.0000 of $0.50 spent" in capsys.readouterr().out


# ---- one run ----

def test_a_call_whose_usage_never_arrived_is_booked_with_an_estimate_once(ledger):
    tracker = DailySpendTracker(0.05, ledger, ANN)
    tracker.settle_unknown()
    assert tracker.spent_usd == 0           # nothing was started
    tracker.check()
    tracker.check()                         # the first call brought no usage
    tracker.add("gpt-4o-mini", 2000, 0)
    tracker.settle_unknown()
    assert tracker.spent_usd == pytest.approx(UNKNOWN_CALL_USD + cost_usd("gpt-4o-mini", 2000, 0))
    assert "user 7: $0.0013" in ledger.report() and "2 model call(s)" in ledger.report()


def test_the_cap_of_one_run_still_applies(ledger):
    tracker = DailySpendTracker(0.001, ledger, ANN)
    tracker.check()
    tracker.add("gpt-4o-mini", 10_000, 0)
    with pytest.raises(BudgetExceeded) as stopped:
        tracker.check()
    assert stopped.value.status == "ERROR"


# ---- the endpoints ----

BODY = {"user_message": "High protein dinner under $20, allergic to shellfish", "session_id": "sess_1", "user_id": ANN,
        "source_mode": "PUBLIC"}
both_engines = pytest.mark.parametrize("engine", ["handwritten", "langgraph"])


@pytest.fixture(autouse=True)
def reset_overrides():
    yield
    app.dependency_overrides.clear()
    for name in ("checkpointer", "checkpointer_stack"):
        if hasattr(app.state, name):
            delattr(app.state, name)


@pytest.fixture
def service(backend, tmp_path):
    def use(llm, **settings):
        configured = Settings(_env_file=None, openai_api_key=SecretStr("sk-test"),
                              agent_checkpoint_db=tmp_path / "checkpoints.sqlite", **settings)
        app.dependency_overrides[get_client] = lambda: llm
        app.dependency_overrides[get_backend] = lambda: backend
        app.dependency_overrides[get_nutrition] = lambda: NUTRITION
        app.dependency_overrides[get_settings] = lambda: configured
        return TestClient(app, headers=AUTH)
    return use


def todays_report(tmp_path):
    return DailyLedger(tmp_path / "spend.sqlite", 1, 1).report()


@both_engines
@pytest.mark.parametrize("caps,status", [({"agent_daily_cap_usd": 0}, "DAILY_LIMIT"),
                                         ({"agent_user_daily_cap_usd": 0}, "USER_DAILY_LIMIT")])
def test_over_a_cap_the_model_is_not_called_and_the_status_says_why(service, backend, engine, caps, status):
    llm = FakeLLM()
    response = service(llm, agent_engine=engine, **caps).post("/v1/recommend", json=BODY)

    data = response.json()
    assert response.status_code == 200 and data["status"] == status and data["recommendation"] is None
    assert llm.calls == [] and data["llm_calls"] == 0 and data["cost_usd"] == 0
    assert backend.traces[0]["status"] == status        # visible on the Trace page


@both_engines
def test_a_cap_reached_during_a_run_stops_it_before_the_next_call(service, backend, engine):
    llm = FakeLLM(tool_reply(SEARCH_OK, prompt=200_000, completion=0), final_reply(recommendation()))     # $0.03
    http = service(llm, agent_engine=engine, agent_user_daily_cap_usd=0.02)

    assert http.post("/v1/recommend", json=BODY).json()["status"] == "USER_DAILY_LIMIT"
    assert len(llm.calls) == 1
    # Still over the cap with the next message, while another user gets an answer.
    assert http.post("/v1/recommend", json=BODY).json()["status"] == "USER_DAILY_LIMIT"
    assert len(llm.calls) == 1
    llm.script[:] = [tool_reply(SEARCH_OK), final_reply(recommendation())]
    assert http.post("/v1/recommend", json={**BODY, "user_id": BOB}).json()["status"] == "SUCCESS"


@both_engines
def test_what_a_normal_run_cost_is_in_the_ledger(service, engine, tmp_path):
    llm = FakeLLM(tool_reply(SEARCH_OK, prompt=10_000, completion=0), final_reply(recommendation(), prompt=10_000, completion=0))
    data = service(llm, agent_engine=engine).post("/v1/recommend", json=BODY).json()
    assert data["cost_usd"] == pytest.approx(0.003)
    assert "user 7: $0.0030 of $1.00, 2 model call(s)" in todays_report(tmp_path)


@both_engines
def test_a_run_cut_off_by_the_deadline_still_books_what_it_cost(service, engine, tmp_path):
    class FirstFastThenSlow(FakeLLM):
        async def _create(self, **kwargs):
            if self.calls:
                await asyncio.sleep(10)
            return await super()._create(**kwargs)

    llm = FirstFastThenSlow(tool_reply(SEARCH_OK, prompt=10_000, completion=0))
    data = service(llm, agent_engine=engine, agent_deadline_s=1.0).post("/v1/recommend", json=BODY).json()

    assert data["status"] == "ERROR" and "deadline" in data["error"]
    assert data["llm_calls"] == 1 and data["cost_usd"] == pytest.approx(0.0015 + UNKNOWN_CALL_USD)
    assert "user 7: $0.0025 of $1.00, 2 model call(s)" in todays_report(tmp_path)


def test_a_call_that_failed_costs_nothing(service, tmp_path):
    error = openai.APIConnectionError(request=httpx.Request("POST", "https://api.openai.com/v1/chat/completions"))
    assert service(FakeLLM(error)).post("/v1/recommend", json=BODY).json()["status"] == "ERROR"
    assert "user 7: $0.0000 of $1.00, 1 model call(s)" in todays_report(tmp_path)


def test_an_answer_without_usage_is_booked_with_an_estimate(service, tmp_path):
    reply = final_reply(NO_MATCH)
    reply.usage = None
    assert service(FakeLLM(reply)).post("/v1/recommend", json=BODY).json()["status"] == "SUCCESS"
    assert "user 7: $0.0010 of $1.00" in todays_report(tmp_path)


def test_an_unusable_ledger_means_no_model_call(service, tmp_path):
    (tmp_path / "spend.sqlite").mkdir()
    llm = FakeLLM()
    data = service(llm).post("/v1/recommend", json=BODY).json()
    assert data["status"] == "ERROR" and "ledger" in data["error"] and llm.calls == []


def test_answering_a_question_over_the_cap_ends_the_run_without_a_model_call(service, backend):
    question = {**BODY, "user_message": "dinner under $3", "allow_questions": True}
    llm = FakeLLM(tool_reply(("search_meals", {"max_price": 3}), prompt=200_000, completion=0))
    http = service(llm, agent_engine="langgraph", agent_user_daily_cap_usd=0.02)
    with http:
        paused = http.post("/v1/recommend", json=question).json()
        assert paused["status"] == "NEEDS_INPUT"
        answer = {"user_id": ANN, "decision": "raise_budget", "max_price": 20}
        data = http.post(f"/v1/recommend/{paused['thread_id']}/resume", json=answer).json()
        again = http.post(f"/v1/recommend/{paused['thread_id']}/resume", json=answer)

    assert data["status"] == "USER_DAILY_LIMIT" and len(llm.calls) == 1
    assert again.status_code == 409                     # ended, so the clean-up will not call it abandoned
    assert [t["status"] for t in backend.traces] == ["USER_DAILY_LIMIT"]


def test_ping_counts_for_everybody_and_stops_at_the_cap(tmp_path):
    fake = FakeClient()
    app.dependency_overrides[get_client] = lambda: fake
    app.dependency_overrides[get_settings] = lambda: Settings(
        _env_file=None, openai_model="test-model", agent_daily_cap_usd=UNKNOWN_CALL_USD)
    http = TestClient(app, headers=AUTH)

    assert [http.post("/ping").status_code for _ in range(2)] == [200, 429]
    assert len(fake.calls) == 1 and "no user: $0.0010" in todays_report(tmp_path)


# ---- configuration ----

def test_a_model_without_a_known_price_stops_the_start(monkeypatch):
    monkeypatch.setenv("AGENT_MODEL", "some-new-model")
    get_settings.cache_clear()
    with pytest.raises(RuntimeError, match="some-new-model.*no known price"), TestClient(app):
        pass


@pytest.mark.parametrize("value", ["-0.1", "inf", "nan", "lots"])
def test_a_cap_that_makes_no_sense_is_a_configuration_error(monkeypatch, value):
    monkeypatch.setenv("AGENT_DAILY_CAP_USD", value)
    with pytest.raises(ValidationError):
        Settings()


def test_the_default_caps_are_on():
    settings = Settings()
    assert (settings.agent_daily_cap_usd, settings.agent_user_daily_cap_usd) == (0.50, 0.10)
