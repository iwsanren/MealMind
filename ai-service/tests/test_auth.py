"""Who may call ai-service: the service token, the startup check, and what must never be logged."""

import json
import logging

import pytest
from fastapi.testclient import TestClient
from pydantic import SecretStr

from app.auth import ServiceTokenError, check_service_tokens
from app.config import Settings, get_settings
from app.main import app, get_backend, get_client, get_nutrition
from tests.conftest import AI_SERVICE_TOKEN, AUTH, INTERNAL_TOKEN
from tests.test_agent import NO_MATCH, NUTRITION, FakeLLM, final_reply

BODY = {"user_message": "dinner", "session_id": "s", "user_id": 7, "source_mode": "PUBLIC"}


@pytest.fixture
def llm(backend):
    """The model that must stay untouched when a call is refused."""
    fake = FakeLLM(final_reply(NO_MATCH))
    app.dependency_overrides[get_client] = lambda: fake
    app.dependency_overrides[get_backend] = lambda: backend
    app.dependency_overrides[get_nutrition] = lambda: NUTRITION
    yield fake
    app.dependency_overrides.clear()


def test_every_endpoint_except_health_needs_the_token(llm):
    """Walks over the endpoints the service really has, so a new one that is not protected fails here."""
    http = TestClient(app)
    statuses = {f"{method} {path}": http.request(method, path.replace("{thread_id}", "run_1")).status_code
                for path, methods in app.openapi()["paths"].items() for method in methods}

    assert statuses == {"get /health": 200, "post /ping": 401, "post /v1/recommend": 401,
                        "post /v1/recommend/{thread_id}/resume": 401}


@pytest.mark.parametrize("header", [
    None, "", "Bearer", "Bearer ", AI_SERVICE_TOKEN, f"Basic {AI_SERVICE_TOKEN}", f"Bearer {AI_SERVICE_TOKEN}x",
    f"Bearer {AI_SERVICE_TOKEN[:-1]}", f"Bearer {AI_SERVICE_TOKEN.upper()}",
    f"Bearer {INTERNAL_TOKEN}",  # the token for the other direction
    "Bearer \u00e4\u00f6\u00fc".encode(),
])
def test_a_missing_or_wrong_token_is_a_401_and_never_reaches_the_model(llm, header):
    headers = {} if header is None else {"Authorization": header}
    response = TestClient(app).post("/v1/recommend", json=BODY, headers=headers)

    assert response.status_code == 401 and response.json() == {"detail": "Authentication required"}
    assert response.headers["WWW-Authenticate"] == "Bearer"
    assert llm.calls == []


def test_the_right_token_is_accepted_whatever_the_case_of_the_scheme(llm):
    response = TestClient(app).post("/v1/recommend", json=BODY, headers={"Authorization": f"bearer {AI_SERVICE_TOKEN}"})
    assert response.status_code == 200 and response.json()["status"] == "SUCCESS"


def test_an_unconfigured_service_lets_nobody_in(llm, monkeypatch):
    # The startup check prevents this state. If it were ever skipped, an empty token must still not match an empty one.
    monkeypatch.delenv("MEALMIND_AI_SERVICE_TOKEN")
    get_settings.cache_clear()
    http = TestClient(app, raise_server_exceptions=False)
    assert http.post("/v1/recommend", json=BODY, headers={"Authorization": "Bearer "}).status_code == 500
    assert llm.calls == []


# ---- startup ----

def test_the_service_starts_with_two_proper_tokens():
    with TestClient(app) as http:
        assert http.get("/health").status_code == 200


@pytest.mark.parametrize("variable", ["MEALMIND_AI_SERVICE_TOKEN", "MEALMIND_INTERNAL_TOKEN"])
@pytest.mark.parametrize("value", [None, "", "   ", "short-fake-token"])
def test_the_service_does_not_start_without_a_proper_token(monkeypatch, variable, value):
    if value is None:
        monkeypatch.delenv(variable)
    else:
        monkeypatch.setenv(variable, value)
    with pytest.raises(ServiceTokenError, match=f"{variable} is missing or too short") as excinfo, TestClient(app):
        pass
    assert "short-fake-token" not in str(excinfo.value)


def test_the_two_tokens_must_differ():
    same = SecretStr(INTERNAL_TOKEN)
    with pytest.raises(ServiceTokenError, match="two different values") as excinfo:
        check_service_tokens(Settings(mealmind_ai_service_token=same, mealmind_internal_token=same))
    assert INTERNAL_TOKEN not in str(excinfo.value)


# ---- nothing secret in the log ----

def test_neither_the_real_nor_the_presented_token_is_logged(llm, caplog):
    caplog.set_level(logging.DEBUG)
    wrong = "fake-wrong-token-for-tests-0123456789"
    http = TestClient(app)
    http.post("/v1/recommend", json=BODY, headers={"Authorization": f"Bearer {wrong}"})
    http.post("/v1/recommend", json=BODY, headers=AUTH)

    assert "Refused a call to /v1/recommend" in caplog.text  # the log was captured, so the checks below mean something
    for secret in (wrong, AI_SERVICE_TOKEN, INTERNAL_TOKEN):
        assert secret not in caplog.text
        assert secret not in repr(get_settings()) and secret not in json.dumps(get_settings().model_dump(mode="json"))
