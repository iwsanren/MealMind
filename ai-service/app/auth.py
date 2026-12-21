"""The two service tokens: ai-service checks one on every paid endpoint and sends the other to the Java backend.

They are different on purpose, so whoever gets hold of one cannot use it in the other direction. Neither value may ever
be logged or put into an error message. See docs/security.md.
"""

import hmac
import logging

from fastapi import Depends, HTTPException, Request
from pydantic import SecretStr

from app.config import Settings, get_settings

logger = logging.getLogger("ai-service")

MIN_TOKEN_BYTES = 32


class ServiceTokenError(RuntimeError):
    """A service token is missing, too short or used twice. The message names the variable, never the value."""


def _token(value: SecretStr | None, variable: str) -> str:
    token = value.get_secret_value().strip() if value is not None else ""
    if len(token.encode()) < MIN_TOKEN_BYTES:
        raise ServiceTokenError(f"{variable} is missing or too short: set it to a random value of at least "
                                f"{MIN_TOKEN_BYTES} bytes (see docs/security.md)")
    return token


def incoming_token(settings: Settings) -> str:
    """What a caller of this service must present."""
    return _token(settings.mealmind_ai_service_token, "MEALMIND_AI_SERVICE_TOKEN")


def internal_token(settings: Settings) -> str:
    """What this service presents to the backend's /internal/** endpoints."""
    return _token(settings.mealmind_internal_token, "MEALMIND_INTERNAL_TOKEN")


def check_service_tokens(settings: Settings) -> None:
    """Called at startup: refuse to run unprotected instead of finding out with the first request."""
    if incoming_token(settings) == internal_token(settings):
        raise ServiceTokenError("MEALMIND_AI_SERVICE_TOKEN and MEALMIND_INTERNAL_TOKEN must be two different values")


async def require_service_token(request: Request, settings: Settings = Depends(get_settings)) -> None:
    """Only the Java backend may call. Without a configured token this raises, so it can never let a caller in."""
    expected = incoming_token(settings)
    scheme, _, presented = request.headers.get("Authorization", "").partition(" ")
    # compare_digest takes the same time wherever the first difference is, so the answer time does not help guessing.
    matches = hmac.compare_digest(presented.strip().encode(), expected.encode())
    if scheme.lower() != "bearer" or not matches:
        logger.warning("Refused a call to %s: missing or wrong service token", request.scope["route"].path)
        raise HTTPException(status_code=401, detail="Authentication required", headers={"WWW-Authenticate": "Bearer"})
