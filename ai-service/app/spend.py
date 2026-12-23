"""Token prices, a spending cap for one run, and the daily spending caps of the service."""

import logging
import sqlite3
from collections.abc import Callable
from contextlib import closing
from datetime import datetime, timezone
from pathlib import Path

logger = logging.getLogger("ai-service.spend")

# USD per 1M tokens (input, output), standard tier, copied from the official OpenAI pricing page on 2026-10-05
# (https://developers.openai.com/api/docs/pricing). An unknown model raises instead of guessing a price.
PRICES_PER_MILLION: dict[str, tuple[float, float]] = {
    "gpt-4o-mini": (0.15, 0.60),
    "gpt-4.1-mini": (0.40, 1.60),
    "gpt-4.1-nano": (0.10, 0.40),
    "gpt-5-mini": (0.25, 2.00),
    "gpt-5.4-mini": (0.75, 4.50),
    "gpt-5.4-nano": (0.20, 1.25),
}


def check_price_known(model: str) -> None:
    """At start-up: otherwise the first request would find out, after the call was paid for and without booking it."""
    if model not in PRICES_PER_MILLION:
        raise RuntimeError(f"AGENT_MODEL '{model}' has no known price, so its cost cannot be limited; "
                           "add it to PRICES_PER_MILLION in app/spend.py")


def cost_usd(model: str, prompt_tokens: int, completion_tokens: int) -> float:
    if model not in PRICES_PER_MILLION:
        raise KeyError(f"no known price for model '{model}'; add it to PRICES_PER_MILLION from the official pricing page")
    in_price, out_price = PRICES_PER_MILLION[model]
    return (prompt_tokens * in_price + completion_tokens * out_price) / 1_000_000


class BudgetExceeded(Exception):
    """No further model call may be made. `status` is the name of the app.agent.Status the run ends with."""

    def __init__(self, message: str, status: str = "ERROR"):
        super().__init__(message)
        self.status = status


class SpendTracker:
    """Accumulates cost across calls and refuses further calls once the cap would be crossed."""

    def __init__(self, cap_usd: float):
        self.cap_usd = cap_usd
        self.spent_usd = 0.0
        self.calls = 0

    def check(self) -> None:
        if self.spent_usd >= self.cap_usd:
            raise BudgetExceeded(f"spend cap ${self.cap_usd:.2f} reached (${self.spent_usd:.4f} spent)")

    def add(self, model: str, prompt_tokens: int, completion_tokens: int) -> float:
        cost = cost_usd(model, prompt_tokens, completion_tokens)
        self.spent_usd += cost
        self.calls += 1
        return cost


NO_USER = 0                 # a call that belongs to nobody (/ping): only the cap for everybody applies
UNKNOWN_CALL_USD = 0.001    # booked for a call whose usage we never saw; a normal call costs about $0.0006
_NANO = 1_000_000_000       # stored as whole nano-dollars, so that adding up small amounts has no rounding errors


def _utc_day() -> str:
    return datetime.now(timezone.utc).date().isoformat()


class DailyLedger:
    """What was spent per day (UTC) and user, in a small SQLite file, so a restart does not reset the caps.

    Every call opens the file for a moment: no connection to share or close, and the writes are rare and tiny next to a
    model call. One process: two calls at the same moment are both allowed before either is booked, so the caps can be
    passed by one call per run in progress. See docs/security.md.
    """

    def __init__(self, path: Path, cap_usd: float, user_cap_usd: float, today: Callable[[], str] = _utc_day):
        self._path = path
        self._cap = round(cap_usd * _NANO)
        self._user_cap = round(user_cap_usd * _NANO)
        self._today = today

    def _open(self) -> sqlite3.Connection:
        self._path.parent.mkdir(parents=True, exist_ok=True)
        db = sqlite3.connect(self._path, timeout=1.0)
        try:
            db.execute("CREATE TABLE IF NOT EXISTS daily_spend (day TEXT NOT NULL, user_id INTEGER NOT NULL, "
                       "nano_usd INTEGER NOT NULL, calls INTEGER NOT NULL, PRIMARY KEY (day, user_id))")
        except sqlite3.Error:
            db.close()
            raise
        return db

    def start_call(self, user_id: int) -> None:
        """Raise BudgetExceeded when a cap is reached, otherwise count the call. Counting writes to the file on purpose:
        a file that can be read but not written (disk full) must stop the spending too, because add() would fail."""
        day = self._today()
        try:
            with closing(self._open()) as db, db:
                total, own = db.execute(
                    "SELECT COALESCE(SUM(nano_usd), 0), COALESCE(SUM(CASE WHEN user_id = ? THEN nano_usd END), 0) "
                    "FROM daily_spend WHERE day = ?", (user_id, day)).fetchone()
                if total >= self._cap:
                    raise BudgetExceeded("the daily spending cap is reached", "DAILY_LIMIT")
                if user_id != NO_USER and own >= self._user_cap:
                    raise BudgetExceeded("the daily spending cap of this user is reached", "USER_DAILY_LIMIT")
                self._book(db, day, user_id, nano_usd=0, calls=1)
        except (sqlite3.Error, OSError) as e:
            # Unknown is not "nothing spent": without the ledger nobody can say that there is money left.
            logger.error("spend ledger not usable: %s", type(e).__name__)
            raise BudgetExceeded("the spend ledger is not usable") from e

    def add(self, user_id: int, usd: float) -> None:
        """Book money that is already spent. A failure is only logged: the answer is paid for, and the next start_call
        will fail for the same reason."""
        try:
            with closing(self._open()) as db, db:
                self._book(db, self._today(), user_id, nano_usd=round(usd * _NANO), calls=0)
        except (sqlite3.Error, OSError) as e:
            logger.error("$%.6f could not be booked in the spend ledger: %s", usd, type(e).__name__)

    @staticmethod
    def _book(db: sqlite3.Connection, day: str, user_id: int, *, nano_usd: int, calls: int) -> None:
        db.execute("INSERT INTO daily_spend (day, user_id, nano_usd, calls) VALUES (?, ?, ?, ?) ON CONFLICT (day, user_id) "
                   "DO UPDATE SET nano_usd = nano_usd + excluded.nano_usd, calls = calls + excluded.calls",
                   (day, user_id, nano_usd, calls))

    def report(self) -> str:
        """Today's spending as text, for a person."""
        day = self._today()
        with closing(self._open()) as db:
            rows = db.execute("SELECT user_id, nano_usd, calls FROM daily_spend WHERE day = ? ORDER BY nano_usd DESC",
                              (day,)).fetchall()
        lines = [f"{day} (UTC): ${sum(r[1] for r in rows) / _NANO:.4f} of ${self._cap / _NANO:.2f} spent"]
        lines += [f"  {'no user' if user == NO_USER else f'user {user}'}: ${nano / _NANO:.4f} of "
                  f"${(self._cap if user == NO_USER else self._user_cap) / _NANO:.2f}, {calls} model call(s)"
                  for user, nano, calls in rows]
        return "\n".join(lines)


class DailySpendTracker(SpendTracker):
    """The cap of one run plus the daily caps. Both agent loops already ask before every model call and report after it,
    so they need not know about days or users."""

    def __init__(self, cap_usd: float, ledger: DailyLedger, user_id: int):
        super().__init__(cap_usd)
        self._ledger = ledger
        self._user_id = user_id
        self._unsettled = False     # a call was started and its cost is not booked yet

    def check(self) -> None:
        self.settle_unknown()
        super().check()
        self._ledger.start_call(self._user_id)
        self._unsettled = True

    def add(self, model: str, prompt_tokens: int, completion_tokens: int) -> float:
        cost = super().add(model, prompt_tokens, completion_tokens)
        self._unsettled = False
        self._ledger.add(self._user_id, cost)
        return cost

    def settle_unknown(self) -> None:
        """Book an estimate for a call that was probably paid but whose usage never arrived (cut off by the deadline)."""
        if self._unsettled:
            self._unsettled = False
            self.spent_usd += UNKNOWN_CALL_USD
            self._ledger.add(self._user_id, UNKNOWN_CALL_USD)


def ledger_from(settings) -> DailyLedger:
    return DailyLedger(settings.agent_spend_db, settings.agent_daily_cap_usd, settings.agent_user_daily_cap_usd)


if __name__ == "__main__":      # python -m app.spend: what was spent today
    from app.config import get_settings
    print(ledger_from(get_settings()).report())
