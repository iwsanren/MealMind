"""The limit on how fast the whole service can spend money."""

import pytest
from fastapi.testclient import TestClient
from pydantic import ValidationError

from app.config import Settings, get_settings
from app.main import app, get_client
from app.rate_limit import NANOS_PER_SECOND, TokenBucket
from tests.conftest import AI_SERVICE_TOKEN, AUTH
from tests.test_ping import FakeClient


class Clock:
    now = 100.0  # seconds

    def __call__(self):
        return int(self.now * NANOS_PER_SECOND)


def test_a_burst_is_allowed_then_calls_must_wait_for_the_refill():
    clock = Clock()
    bucket = TokenBucket(per_minute=20, burst=3, clock=clock)  # one new token every 3 seconds

    assert [bucket.take() for _ in range(4)] == [0, 0, 0, 3]
    clock.now += 2
    assert bucket.take() == 1
    clock.now += 0.5
    assert bucket.take() == 1  # half a second left, rounded up
    clock.now += 0.5
    assert [bucket.take(), bucket.take()] == [0, 3]


def test_a_long_pause_never_saves_up_more_than_the_burst():
    clock = Clock()
    bucket = TokenBucket(per_minute=60, burst=2, clock=clock)
    clock.now += 3600
    assert [bucket.take() for _ in range(3)] == [0, 0, 1]


@pytest.fixture
def http(monkeypatch):
    monkeypatch.setenv("OPENAI_MODEL", "test-model")
    monkeypatch.setenv("AGENT_RATE_PER_MINUTE", "1")
    monkeypatch.setenv("AGENT_RATE_BURST", "2")
    get_settings.cache_clear()
    fake = FakeClient()
    app.dependency_overrides[get_client] = lambda: fake
    client = TestClient(app)
    client.fake = fake
    yield client
    app.dependency_overrides.clear()


def test_calls_over_the_limit_get_a_429_and_do_not_reach_the_model(http):
    responses = [http.post("/ping", headers=AUTH) for _ in range(3)]

    assert [r.status_code for r in responses] == [200, 200, 429]
    assert 1 <= int(responses[2].headers["Retry-After"]) <= 60
    assert len(http.fake.calls) == 2
    # one limit for all paid endpoints together; /health is not limited
    assert http.post("/v1/recommend", headers=AUTH, json={}).status_code == 429
    assert http.get("/health").status_code == 200


def test_refused_strangers_do_not_use_up_the_limit(http):
    for _ in range(5):
        assert http.post("/ping", headers={"Authorization": f"Bearer {AI_SERVICE_TOKEN}x"}).status_code == 401
    assert http.post("/ping", headers=AUTH).status_code == 200


@pytest.mark.parametrize("name", ["agent_rate_per_minute", "agent_rate_burst"])
def test_a_limit_that_would_block_everything_is_a_configuration_error(name):
    with pytest.raises(ValidationError):
        Settings(**{name: 0})
