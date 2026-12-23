"""Clean up saved runs (LangGraph checkpoints) that nobody will continue.

A run that pauses for a question stays in SQLite until the person answers. Many never do, so without this module the file
only grows and the run never shows up in the trace table. One sweep looks at every saved run whose last write is older
than the time limit:

    finished (paused earlier, then answered)   -> its trace was stored when it ended: delete
    still waiting for the person               -> store an ABANDONED trace, then delete
    cut off half-way (deadline, restart)       -> store an ERROR trace, then delete

The trace is stored BEFORE the delete: if the backend is down, the run is kept and the next sweep tries again. After twice
the time limit it is deleted anyway, so a backend that never takes the trace cannot make the file grow forever.
"""

import asyncio
import logging
from collections.abc import Awaitable, Callable, Iterator
from contextlib import contextmanager
from datetime import datetime, timedelta, timezone
from typing import Any

from app.agent_graph import RunBusy, close_unfinished, waits_for_answer
from app.audit import record_run

logger = logging.getLogger("ai-service.cleanup")

# Runs this process is working on right now. One process, one event loop: a plain set is enough, because nothing can run
# between the check and the add. A second process on the same file would need a lock in the database instead.
_active: set[str] = set()


@contextmanager
def claim(thread_id: str) -> Iterator[None]:
    """Mark a run as being worked on, or raise RunBusy. It stops a double click from paying for the same answer twice, and
    keeps the sweep away from a run that is being continued at that moment."""
    if thread_id in _active:
        raise RunBusy(thread_id)
    _active.add(thread_id)
    try:
        yield
    finally:
        _active.discard(thread_id)


async def forget(checkpointer: Any, thread_id: str) -> None:
    """Delete one saved run. Best effort: the user's answer must not get lost because a delete failed; the sweep tries again."""
    try:
        await checkpointer.adelete_thread(thread_id)
    except Exception as e:
        logger.warning("saved run %s not deleted: %s", thread_id, type(e).__name__)


async def sweep(checkpointer: Any, backend: Any, *, ttl: timedelta, now: datetime | None = None) -> int:
    """Delete what is older than ttl (see the module text). Returns the number of deleted runs."""
    now = now or datetime.now(timezone.utc)
    # Read everything first and delete afterwards: alist holds the saver's lock while it iterates, so deleting inside the
    # loop would wait for itself forever.
    last_write: dict[str, datetime] = {}
    async for saved in checkpointer.alist(None):
        thread_id, written = saved.config["configurable"]["thread_id"], datetime.fromisoformat(saved.checkpoint["ts"])
        last_write[thread_id] = max(written, last_write.get(thread_id, written))

    deleted = 0
    for thread_id, written in last_write.items():
        age = now - written
        if age < ttl:
            continue
        try:
            with claim(thread_id):
                if await _close(checkpointer, backend, thread_id, ttl) or age >= 2 * ttl:
                    await checkpointer.adelete_thread(thread_id)
                    deleted += 1
        except RunBusy:
            continue    # the person is answering right now
        except Exception as e:      # one unreadable run must not keep the others from being cleaned up
            logger.warning("saved run %s could not be closed: %s", thread_id, type(e).__name__)
            if age >= 2 * ttl:
                await forget(checkpointer, thread_id)
    if deleted:
        logger.info("deleted %d saved run(s)", deleted)
    return deleted


async def _close(checkpointer: Any, backend: Any, thread_id: str, ttl: timedelta) -> bool:
    """Store the trace of a run that never ended. True: nothing is left to store, the run may be deleted."""
    # Read again under the claim: the list above may be older than the person's answer.
    saved = await checkpointer.aget_tuple({"configurable": {"thread_id": thread_id}})
    if saved is None or saved.checkpoint["channel_values"].get("result") is not None:
        return True
    values = saved.checkpoint["channel_values"]
    run = close_unfinished(values, thread_id, waiting=waits_for_answer(saved), minutes=ttl.total_seconds() / 60)
    outcome = await record_run(backend, run, session_id=values["meta"]["session_id"], user_id=values["meta"]["user_id"])
    # A 400 will be a 400 next time too. The usual reason: the trace is already there, because the last sweep stored it
    # and stopped before the delete.
    return outcome.written or "HTTP 400" in (outcome.error or "")


async def sweep_forever(sweep_once: Callable[[], Awaitable[Any]], every: timedelta) -> None:
    """The background task: once at start-up, then again after each interval. A failed sweep never ends it."""
    while True:
        try:
            await sweep_once()
        except Exception as e:
            logger.warning("clean-up of saved runs failed: %s", type(e).__name__)
        await asyncio.sleep(every.total_seconds())
