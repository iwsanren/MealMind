"""Clean-up of saved runs: what is stored in the trace table, what is deleted, and when. Time is passed in, never slept."""

import asyncio
from datetime import datetime, timedelta, timezone

import pytest
from fastapi.testclient import TestClient
from langgraph.checkpoint.sqlite.aio import AsyncSqliteSaver

from app import cleanup
from app.agent import Status
from app.agent_graph import RunBusy, RunFinished, RunNotFound, read_paused, resume_agent_graph
from app.backend import ToolError
from app.config import Settings
from app.main import app
from app.recommend import ResumeRequest, resume_recommendation
from tests.conftest import run
from tests.test_agent import NO_MATCH, NUTRITION, FakeLLM, final_reply
from tests.test_agent_pause import fresh_tools, paused, resume

TTL = timedelta(hours=24)
DECLINE = {"decision": "decline"}


@pytest.fixture
def db(tmp_path):
    return tmp_path / "checkpoints.sqlite"


def with_saver(db, action):
    async def go():
        async with AsyncSqliteSaver.from_conn_string(str(db)) as saver:
            return await action(saver)
    return run(go())


def sweep(db, backend, *, hours):
    """One sweep, as if this many hours had passed."""
    now = datetime.now(timezone.utc) + timedelta(hours=hours)
    return with_saver(db, lambda saver: cleanup.sweep(saver, backend, ttl=TTL, now=now))


def saved_threads(db):
    async def read(saver):
        return {item.config["configurable"]["thread_id"] async for item in saver.alist(None)}
    return with_saver(db, read)


class SlowLLM:
    """A model that never answers; `asked` is set as soon as it was called."""

    def __init__(self):
        self.chat = self.completions = self
        self.asked = asyncio.Event()

    async def create(self, **kwargs):
        self.asked.set()
        await asyncio.sleep(3600)


def cut_off(db, backend):
    """A run whose answer arrived, but which was stopped (deadline) before the model replied."""
    first, _ = paused(db, backend)

    async def go(saver):
        with pytest.raises(asyncio.TimeoutError):
            await asyncio.wait_for(resume_agent_graph(
                SlowLLM(), fresh_tools(backend), thread_id=first.trace_id, decision={"decision": "raise_budget", "max_price": 20},
                checkpointer=saver, model="gpt-4o-mini", user_id=7), 0.3)
    with_saver(db, go)
    return first


# ---- what a sweep does ----

def test_an_unanswered_question_becomes_an_abandoned_trace_and_the_saved_run_is_deleted(db, backend):
    first, _ = paused(db, backend)

    assert sweep(db, backend, hours=25) == 1

    assert saved_threads(db) == set()
    [trace] = backend.traces
    assert (trace["traceId"], trace["sessionId"], trace["userId"], trace["status"]) == (first.trace_id, "sess_1", 7, "ABANDONED")
    assert trace["errorMessage"] == "no answer to the question within 1440 minutes"
    assert [e["type"] for e in trace["events"]] == ["run_start", "llm_call", "tool_call", "interrupt", "final"]
    assert trace["events"][3]["question"]["current_max_price"] == 3
    final = trace["events"][-1]
    assert final["status"] == "ABANDONED" and final["recommendation"] is None and final["usage"]["llm_calls"] == 1
    assert final["constraints"] == {"max_price": 3.0, "exclude_allergens": ["shellfish"]}


def test_a_question_that_is_not_old_enough_is_left_alone(db, backend):
    first, _ = paused(db, backend)

    assert sweep(db, backend, hours=23) == 0

    assert backend.traces == [] and saved_threads(db) == {first.trace_id}
    assert resume(db, backend, FakeLLM(final_reply(NO_MATCH)), DECLINE, thread_id=first.trace_id).status is Status.SUCCESS


def test_an_answered_run_is_deleted_without_a_second_trace(db, backend):
    first, _ = paused(db, backend)
    resume(db, backend, FakeLLM(final_reply(NO_MATCH)), DECLINE, thread_id=first.trace_id)

    assert sweep(db, backend, hours=25) == 1
    assert backend.traces == [] and saved_threads(db) == set()      # the endpoint stored the trace when the run ended


def test_a_run_that_was_cut_off_is_an_error_not_an_abandoned_question(db, backend):
    cut_off(db, backend)

    assert sweep(db, backend, hours=25) == 1

    [trace] = backend.traces
    assert trace["status"] == "ERROR" and "cut off" in trace["errorMessage"]
    assert [e["type"] for e in trace["events"]][-3:] == ["interrupt", "resume", "final"]
    assert saved_threads(db) == set()


def test_without_the_backend_the_run_is_kept_and_the_next_sweep_stores_it(db, backend):
    paused(db, backend)
    store = backend.write_trace

    async def down(payload):
        raise ToolError("backend unreachable (ConnectError)")
    backend.write_trace = down
    assert sweep(db, backend, hours=25) == 0 and len(saved_threads(db)) == 1

    backend.write_trace = store
    assert sweep(db, backend, hours=26) == 1 and [t["status"] for t in backend.traces] == ["ABANDONED"]


def test_after_twice_the_limit_the_run_is_deleted_even_without_a_trace(db, backend):
    paused(db, backend)

    async def down(payload):
        raise ToolError("backend unreachable (ConnectError)")
    backend.write_trace = down

    assert sweep(db, backend, hours=49) == 1 and saved_threads(db) == set()


def test_a_trace_that_is_already_stored_does_not_keep_the_run_forever(db, backend):
    paused(db, backend)

    async def duplicate(payload):
        raise ToolError("backend returned HTTP 400: traceId already exists")
    backend.write_trace = duplicate

    assert sweep(db, backend, hours=25) == 1 and saved_threads(db) == set()


def test_one_unreadable_run_does_not_stop_the_others_and_goes_after_twice_the_limit(db, backend, monkeypatch):
    broken, _ = paused(db, backend)
    fine, _ = paused(db, backend)
    real = cleanup.close_unfinished

    def close(values, thread_id, **kwargs):
        if thread_id == broken.trace_id:
            raise KeyError("tool_context")
        return real(values, thread_id, **kwargs)
    monkeypatch.setattr(cleanup, "close_unfinished", close)

    sweep(db, backend, hours=25)
    assert [t["traceId"] for t in backend.traces] == [fine.trace_id] and saved_threads(db) == {broken.trace_id}
    sweep(db, backend, hours=49)
    assert saved_threads(db) == set()


def test_a_run_that_is_being_continued_is_not_swept(db, backend):
    first, _ = paused(db, backend)
    with cleanup.claim(first.trace_id):
        assert sweep(db, backend, hours=49) == 0
    assert backend.traces == [] and saved_threads(db) == {first.trace_id}


def test_a_failed_delete_is_not_an_error_for_the_caller():
    class Broken:
        async def adelete_thread(self, thread_id):
            raise OSError("disk full")
    run(cleanup.forget(Broken(), "run_1"))      # does not raise


# ---- who may continue a run ----

def test_a_run_that_was_cut_off_cannot_be_resumed(db, backend):
    first = cut_off(db, backend)        # a second answer would be silently ignored: the graph continues with the first one
    with pytest.raises(RunFinished):
        resume(db, backend, FakeLLM(), {"decision": "raise_budget", "max_price": 30}, thread_id=first.trace_id)


def test_someone_elses_finished_run_looks_unknown_too(db, backend):
    first, _ = paused(db, backend)
    resume(db, backend, FakeLLM(final_reply(NO_MATCH)), DECLINE, thread_id=first.trace_id)
    with pytest.raises(RunNotFound):
        with_saver(db, lambda saver: read_paused(saver, first.trace_id, user_id=8))


def test_two_answers_at_the_same_time_run_only_once(db, backend):
    first, _ = paused(db, backend)
    settings = Settings(_env_file=None, agent_deadline_s=0.5)
    answer = ResumeRequest(user_id=7, decision="raise_budget", max_price=20)

    async def go(saver):
        slow = SlowLLM()
        kwargs = dict(backend=backend, nutrition=NUTRITION, settings=settings, checkpointer=saver)
        one = asyncio.create_task(resume_recommendation(first.trace_id, answer, client=slow, **kwargs))
        await asyncio.wait_for(slow.asked.wait(), 5)
        # The second answer never reaches a model, and it does not disturb the first one.
        unused = FakeLLM()
        with pytest.raises((RunBusy, RunFinished)):
            await resume_recommendation(first.trace_id, answer, client=unused, **kwargs)
        assert unused.calls == []
        return await one
    assert with_saver(db, go).status is Status.ERROR        # the slow one ran into its deadline


def test_a_claim_ends_with_the_block_even_after_an_error():
    with pytest.raises(ValueError):
        with cleanup.claim("run_1"):
            with pytest.raises(RunBusy):
                with cleanup.claim("run_1"):
                    pass
            raise ValueError
    with cleanup.claim("run_1"):
        pass


# ---- the background task ----

def test_the_background_task_starts_at_once_and_survives_a_failed_sweep():
    calls = []

    async def once():
        calls.append(1)
        if len(calls) == 1:
            raise OSError("database is locked")

    async def go():
        task = asyncio.create_task(cleanup.sweep_forever(once, timedelta(0)))
        while len(calls) < 3:
            await asyncio.sleep(0)
        task.cancel()
    run(asyncio.wait_for(go(), 5))


@pytest.fixture
def service(db, monkeypatch, backend):
    """The real start-up with the LangGraph engine, the test's database file and the fake backend."""
    monkeypatch.setenv("AGENT_ENGINE", "langgraph")
    monkeypatch.setenv("AGENT_CHECKPOINT_DB", str(db))
    monkeypatch.setenv("AGENT_PAUSE_TTL_MINUTES", "1")
    monkeypatch.setattr("app.main.shared_backend", lambda app, settings: backend)
    yield
    for name in ("checkpointer", "checkpointer_stack"):
        if hasattr(app.state, name):
            delattr(app.state, name)


def test_the_service_sweeps_in_the_background_when_it_starts(service, db, backend, monkeypatch):
    paused(db, backend)
    swept = []
    real = cleanup.sweep

    async def later(saver, backend, *, ttl):
        swept.append((ttl, await real(saver, backend, ttl=ttl, now=datetime.now(timezone.utc) + timedelta(minutes=2))))
    monkeypatch.setattr("app.main.sweep", later)

    with TestClient(app) as client:
        for _ in range(200):
            client.get("/health")       # gives the event loop time for the background task
            if swept:
                break
    assert swept == [(timedelta(minutes=1), 1)] and [t["status"] for t in backend.traces] == ["ABANDONED"]


def test_a_service_that_never_saved_a_run_does_not_create_the_file(service, db):
    with TestClient(app) as client:
        for _ in range(20):
            client.get("/health")
    assert not db.exists()
