"""One limit for the whole service, whoever the user is: it caps how fast this process can spend money.

In memory, so it counts per process and starts full after a restart. With N instances the real limit is N times as high;
a shared store such as Redis would be needed then. See docs/security.md.
"""

import logging
import time
from collections.abc import Callable

from fastapi import Depends, HTTPException, Request

from app.config import Settings, get_settings

logger = logging.getLogger("ai-service")


NANOS_PER_SECOND = 1_000_000_000


class TokenBucket:
    """Up to `burst` calls at once, then a steady rate. Instead of counting tokens it saves up time: each call costs the
    interval between two calls. In whole nanoseconds, because fractions of a token would add up to rounding errors.
    No lock: it runs on the event loop and never awaits between reading and writing."""

    def __init__(self, per_minute: int, burst: int, clock: Callable[[], int] = time.monotonic_ns):
        self._cost = 60 * NANOS_PER_SECOND // per_minute
        self._full = burst * self._cost
        self._clock = clock
        self._saved = self._full
        self._updated = clock()

    def take(self) -> int:
        """0 when the call may go ahead, otherwise the seconds to wait (at least 1)."""
        now = self._clock()
        self._saved = min(self._full, self._saved + now - self._updated)
        self._updated = now
        if self._saved >= self._cost:
            self._saved -= self._cost
            return 0
        return -((self._saved - self._cost) // NANOS_PER_SECOND)  # rounded up to whole seconds


async def limit_rate(request: Request, settings: Settings = Depends(get_settings)) -> None:
    bucket = getattr(request.app.state, "rate_limit", None)
    if bucket is None:
        bucket = TokenBucket(settings.agent_rate_per_minute, settings.agent_rate_burst)
        request.app.state.rate_limit = bucket
    wait = bucket.take()
    if wait:
        logger.warning("Refused a call to %s: rate limit reached", request.scope["route"].path)
        raise HTTPException(status_code=429, detail="Too many requests", headers={"Retry-After": str(wait)})
