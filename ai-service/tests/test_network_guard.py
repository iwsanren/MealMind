"""The test run must never leave the machine: a mistake here would reach the real OpenAI API and cost money.

conftest.py switches two things off for every test: outbound network access (loopback stays open) and the
backend/.env file that Settings would otherwise read. These tests prove that both guards really bite.

203.0.113.0/24 and 2001:db8::/32 are reserved for documentation (RFC 5737, RFC 3849) and never route anywhere, and
.invalid is a reserved top-level domain, so even a failing guard could not reach a real server with these addresses.
"""

import asyncio
import socket
import time

import httpx
import pytest

from app.config import Settings, get_settings

EXTERNAL_IPV4 = "203.0.113.1"
EXTERNAL_IPV6 = "2001:db8::1"
EXTERNAL_NAME = "api.example.invalid"


def test_a_dns_lookup_of_an_external_name_is_blocked():
    with pytest.raises(OSError, match="blocked"):
        socket.getaddrinfo(EXTERNAL_NAME, 443)


def test_a_dns_lookup_given_as_bytes_is_blocked_too():
    # asyncio hands host names to getaddrinfo as bytes; the guard must not be fooled by that.
    with pytest.raises(OSError, match="blocked"):
        socket.getaddrinfo(EXTERNAL_NAME.encode(), 443)


@pytest.mark.parametrize("family, address", [
    (socket.AF_INET, (EXTERNAL_IPV4, 443)),
    (socket.AF_INET6, (EXTERNAL_IPV6, 443, 0, 0)),
])
def test_a_plain_socket_cannot_connect_to_an_external_address(family, address):
    with socket.socket(family) as sock:
        with pytest.raises(OSError, match="blocked"):
            sock.connect(address)
        with pytest.raises(OSError, match="blocked"):
            sock.connect_ex(address)


def test_create_connection_to_an_external_ip_is_blocked():
    with pytest.raises(OSError, match="blocked"):
        socket.create_connection((EXTERNAL_IPV4, 443), timeout=1)


def test_asyncio_cannot_open_a_connection_to_a_literal_external_ip():
    # On Windows the Proactor loop connects to a literal IP without DNS and without socket.connect.
    started = time.perf_counter()
    with pytest.raises(OSError, match="blocked"):
        asyncio.run(asyncio.open_connection(EXTERNAL_IPV4, 443))
    assert time.perf_counter() - started < 2, "must fail at once, not after a connect timeout"


@pytest.mark.parametrize("url", [f"http://{EXTERNAL_IPV4}/", f"http://[{EXTERNAL_IPV6}]/", f"https://{EXTERNAL_NAME}/"])
def test_the_http_client_the_app_uses_cannot_reach_an_external_host(url):
    async def fetch():
        async with httpx.AsyncClient(timeout=5) as client:
            return await client.get(url)

    started = time.perf_counter()
    with pytest.raises(httpx.ConnectError):
        asyncio.run(fetch())
    assert time.perf_counter() - started < 2, "must fail at once, not after a connect timeout"


def test_loopback_names_and_addresses_pass_the_dns_guard():
    for host in ("localhost", "127.0.0.1", "::1", None):
        assert socket.getaddrinfo(host, 8080), host


def test_a_plain_socket_can_still_connect_to_loopback():
    with socket.create_server(("127.0.0.1", 0)) as server:
        port = server.getsockname()[1]
        with socket.create_connection(("127.0.0.1", port), timeout=2):
            pass


def test_asyncio_can_still_connect_to_loopback():
    async def connect_to_local_server():
        server = await asyncio.start_server(lambda reader, writer: writer.close(), "127.0.0.1", 0)
        port = server.sockets[0].getsockname()[1]
        try:
            _, writer = await asyncio.open_connection("127.0.0.1", port)
            writer.close()
            await writer.wait_closed()
        finally:
            server.close()
            await server.wait_closed()

    asyncio.run(connect_to_local_server())


def test_settings_do_not_read_the_env_file_during_tests():
    assert Settings.model_config["env_file"] is None
    assert not Settings().has_api_key
    assert not get_settings().has_api_key


def test_an_env_file_is_read_when_the_switch_is_off(tmp_path, monkeypatch):
    # Control for the test above: pydantic does read a file here, so a missing key really means "file not read".
    env_file = tmp_path / "fake.env"
    env_file.write_text("OPENAI_API_KEY=sk-fake-from-a-test-file\n", encoding="utf-8")
    monkeypatch.setitem(Settings.model_config, "env_file", env_file)
    assert Settings().has_api_key
    monkeypatch.setitem(Settings.model_config, "env_file", None)
    assert not Settings().has_api_key


def test_a_settings_object_cached_by_one_test_is_left_behind(tmp_path, monkeypatch):
    # Leaves a cached Settings with a key in get_settings()'s lru_cache on purpose; the next test checks it is gone.
    env_file = tmp_path / "fake.env"
    env_file.write_text("OPENAI_API_KEY=sk-fake-from-a-test-file\n", encoding="utf-8")
    monkeypatch.setitem(Settings.model_config, "env_file", env_file)
    get_settings.cache_clear()
    assert get_settings().has_api_key
    assert get_settings.cache_info().currsize == 1


def test_the_settings_cache_does_not_leak_from_the_previous_test():
    # Depends on running right after the test above (pytest runs a file's tests in order).
    assert get_settings.cache_info().currsize == 0
    assert not get_settings().has_api_key
