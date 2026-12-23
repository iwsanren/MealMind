import asyncio
import ipaddress
import socket
from asyncio import proactor_events

import pytest

from app.config import Settings, get_settings
from app.fake_backend import FakeBackend
from app.main import app

_CONFIG_ENV_VARS = [
    "OPENAI_API_KEY", "OPENAI_MODEL", "LLM_API_URL", "AGENT_MODEL", "AGENT_TEMPERATURE", "LLM_TIMEOUT_S",
    "LLM_MAX_RETRIES", "AGENT_PROMPT_VERSION", "AGENT_MAX_ROUNDS", "AGENT_MAX_FORMAT_RETRIES", "AGENT_MAX_VERIFY_RETRIES", "INTERNAL_API_BASE_URL", "BACKEND_TIMEOUT_S", "NUTRITION_REFERENCE_FILE",
    "AGENT_DEADLINE_S", "AGENT_REQUEST_CAP_USD", "AGENT_ENGINE", "AGENT_CHECKPOINT_DB",
    "AGENT_PAUSE_TTL_MINUTES", "AGENT_PAUSE_SWEEP_MINUTES",
    "AGENT_RATE_PER_MINUTE", "AGENT_RATE_BURST", "AGENT_DAILY_CAP_USD", "AGENT_USER_DAILY_CAP_USD",
]

# Obvious fakes, long enough to pass the startup check. AUTH is what the Java backend would send.
AI_SERVICE_TOKEN = "fake-ai-service-token-for-tests-0123456789"
INTERNAL_TOKEN = "fake-internal-token-for-tests-0123456789"
AUTH = {"Authorization": f"Bearer {AI_SERVICE_TOKEN}"}


@pytest.fixture(autouse=True)
def isolated_env(monkeypatch, tmp_path):
    """Settings reads real environment variables; a developer shell must not change test outcomes."""
    for name in _CONFIG_ENV_VARS:
        monkeypatch.delenv(name, raising=False)
    monkeypatch.setenv("MEALMIND_AI_SERVICE_TOKEN", AI_SERVICE_TOKEN)
    monkeypatch.setenv("MEALMIND_INTERNAL_TOKEN", INTERNAL_TOKEN)
    monkeypatch.setenv("AGENT_SPEND_DB", str(tmp_path / "spend.sqlite"))     # never the ledger of the developer


@pytest.fixture(autouse=True)
def fresh_rate_limit():
    """The limiter lives in app.state, which all tests share; the calls of one test must not count for the next."""
    app.state.rate_limit = None


@pytest.fixture(autouse=True)
def settings_ignore_the_env_file(monkeypatch):
    """Settings also reads backend/.env, which on a developer machine holds a real API key.

    Passing _env_file=None in every test is easy to forget once, so switch the file off at the source. Explicit
    Settings(_env_file=...) calls still work. get_settings() is cached, so a Settings built before this patch (or by
    an earlier test) must not survive into this one.
    """
    monkeypatch.setitem(Settings.model_config, "env_file", None)
    get_settings.cache_clear()
    yield
    get_settings.cache_clear()


def _is_local(address) -> bool:
    """True for loopback and for addresses that cannot leave the machine; everything else is external."""
    if not isinstance(address, (tuple, list)):
        return True  # AF_UNIX path
    host = address[0]
    if host is None:
        return True  # bind-style lookup, no remote peer
    if isinstance(host, bytes):  # asyncio passes host names to getaddrinfo as bytes
        host = host.decode("ascii", "replace")
    if host.lower() == "localhost":
        return True
    try:
        return ipaddress.ip_address(host.split("%")[0]).is_loopback  # "%" is an IPv6 scope id
    except ValueError:
        return False


def _blocked(address) -> OSError:
    return OSError(f"blocked: tests may only talk to loopback, not {address!r}")


@pytest.fixture(autouse=True)
def no_external_network(monkeypatch):
    """Fail any test that tries to leave the machine, so a mistake can never reach the real OpenAI API (and its bill).

    Loopback stays open: the event loop's own socketpair and the localhost:8080 probe of the parity tests need it.
    Three layers, because no single hook sees every path:
    - DNS lookups (host names such as api.openai.com),
    - socket.connect (the selector event loop, plain sockets),
    - the Windows Proactor loop's sock_connect, which connects to a literal IP without DNS or socket.connect.
    """
    real_getaddrinfo = socket.getaddrinfo
    real_connect = socket.socket.connect
    real_connect_ex = socket.socket.connect_ex
    real_sock_connect = proactor_events.BaseProactorEventLoop.sock_connect

    def getaddrinfo(host, *args, **kwargs):
        if not _is_local((host,)):
            raise _blocked(host)
        return real_getaddrinfo(host, *args, **kwargs)

    def connect(self, address):
        if not _is_local(address):
            raise _blocked(address)
        return real_connect(self, address)

    def connect_ex(self, address):
        if not _is_local(address):
            raise _blocked(address)
        return real_connect_ex(self, address)

    async def sock_connect(self, sock, address):
        if not _is_local(address):
            raise _blocked(address)
        return await real_sock_connect(self, sock, address)

    monkeypatch.setattr(socket, "getaddrinfo", getaddrinfo)
    monkeypatch.setattr(socket.socket, "connect", connect)
    monkeypatch.setattr(socket.socket, "connect_ex", connect_ex)
    monkeypatch.setattr(proactor_events.BaseProactorEventLoop, "sock_connect", sock_connect)


def run(coro):
    return asyncio.run(coro)


SLOT_OPTIONS = {
    "mealTime": ["Breakfast", "Lunch", "Dinner"],
    "mood": ["Tired", "Happy", "Want to Treat Myself"],
    "scene": ["Work", "Home"],
    "healthGoal": ["High Protein", "Light", "Fat Loss"],
    "cuisine": ["Western", "Healthy Food"],
    "taste": ["Savory", "Sweet"],
    "convenience": ["Quick", "Easy Takeout"],
}


def meal(id, name, price=10.0, protein=20.0, calories=500, allergens=(), source="PUBLIC", owner=None, **tags):
    """A meal in the backend's JSON shape. Pass allergens=None for 'unknown'."""
    base = {"id": id, "sourceType": source, "ownerUserId": owner, "name": name,
            "mealTime": ["Dinner"], "mood": [], "scene": [], "healthGoal": [], "cuisine": [], "taste": [], "convenience": [],
            "price": price, "proteinG": protein, "calories": calories,
            "allergens": None if allergens is None else list(allergens)}
    base.update(tags)
    return base


@pytest.fixture
def catalog():
    return [
        meal(1, "Chicken Bowl", price=12.5, protein=38.0, allergens=["milk"], healthGoal=["High Protein"]),
        meal(2, "Shrimp Pasta", price=14.0, protein=24.0, allergens=["shellfish", "wheat"], healthGoal=["High Protein"]),
        meal(3, "Oats", price=6.5, protein=8.0, allergens=[], healthGoal=["Light"]),
        meal(4, "Mystery Stew", price=None, protein=None, calories=None, allergens=None),
        meal(5, "Luxury Steak", price=40.0, protein=50.0, allergens=[], healthGoal=["High Protein"]),
    ]


@pytest.fixture
def backend(catalog):
    return FakeBackend(catalog, slot_options=SLOT_OPTIONS)
