# Pause-and-ask: the agent's budget question

When no meal fits the budget and the allergen limits, the agent can stop, ask whether the budget may be raised, and continue with the answer. This page says how that works across the three parts, how to switch it on, and what happens to questions nobody answers.

## 1. Switches

| Variable | Read by | Default | Meaning |
|---|---|---|---|
| `MEALMIND_AGENT_ENABLED` | backend | `false` | The chat may call the agent at all |
| `MEALMIND_AGENT_ALLOW_QUESTIONS` | backend | `false` | The agent may ask. Off: `allow_questions` is not in the request body at all, so ai-service gets exactly what it got before the switch existed |
| `AGENT_ENGINE` | ai-service | `handwritten` | Must be `langgraph`: only that loop can save a run and continue it |
| `AGENT_PAUSE_TTL_MINUTES` | ai-service | `1440` | How long a question may stay unanswered |
| `AGENT_PAUSE_SWEEP_MINUTES` | ai-service | `10` | How often saved runs are cleaned up |

Questions on, but ai-service runs the handwritten loop: it answers 400, the chat falls back to the rules with `fallbackReason: AGENT_QUESTIONS_NOT_SUPPORTED`, and the backend log says which variable to set. There is no check at start-up, because ai-service may start later or restart with another engine.

## 2. Data flow

1. The user writes "dinner under €3". The backend sends the message with `allow_questions: true`.
2. The agent's search with only the hard constraints finds nothing. The run is saved in SQLite and ai-service answers `NEEDS_INPUT` with a `thread_id` and the question.
3. The backend stores the question in the session (`slots._meta.question`: thread id, budget, allergens, open or closed) and adds up to three amounts from the database. Each one makes at least one more meal affordable that suits the meal time and the allergen limits.
4. The chat page shows the card. The answer goes to `POST /api/v1/sessions/{sessionId}/recommend/resume`.
5. The backend checks it, ai-service continues the saved run, and from there on it is a normal turn: the second check, the session update and the fallback are the same code.

The second check uses the **new** budget and the **old** allergens. An allergy in the comment is added; nothing in an answer can remove one. The comment also passes the safety gate, because it goes to the model.

## 3. The endpoint

```json
{"threadId": "run_...", "decision": "raise_budget", "maxPrice": 12, "note": "optional"}
```

`decision` is `raise_budget` or `decline`. The user id comes from the login token only, and an answer counts for the rate limit like a message.

| Status | When |
|---|---|
| 200 | A normal reply. It can contain another question (at most two per run) |
| 400 | The amount is not above the current budget or is above 1000, the comment is longer than 300 characters, or a field is missing |
| 404 | The session belongs to someone else, or this chat has no such question |
| 409 | Already answered, being answered right now, replaced by a newer message, or expired |
| 429 | Rate limit |

If the agent fails or times out during the answer, the rules answer with the new budget and the reason, and the question is closed. The run is not continued a second time: LangGraph has already stored the first answer, so a second one would be ignored without a word.

A new message closes the open question. The safety reply does not, because it changes nothing in the session.

## 4. Clean-up (`ai-service/app/cleanup.py`)

A run that never asked anything is deleted as soon as it ends. The others are handled by a sweep at start-up and then every `AGENT_PAUSE_SWEEP_MINUTES`, once their last write is older than `AGENT_PAUSE_TTL_MINUTES`:

| Saved run | Trace | Then |
|---|---|---|
| Finished after an answer | Already stored when it ended | Deleted |
| Still waiting | `ABANDONED`, with the question in it | Deleted |
| Cut off (deadline, restart) | `ERROR` | Deleted |

The trace is stored before the delete. If the backend is down, the run is kept for the next sweep, and deleted without a trace after twice the time limit. A run that is being answered at that moment is left alone.

## 5. Debugging

| Symptom | Look at |
|---|---|
| No question, rules answer with `AGENT_QUESTIONS_NOT_SUPPORTED` | `AGENT_ENGINE` in ai-service |
| No question, the agent says that nothing fits | `MEALMIND_AGENT_ALLOW_QUESTIONS`; or the model searched with tags only, and the question needs a search with nothing but the budget and the allergens |
| 409 on every answer | The question expired or was answered in another tab; the message says which |
| An `ABANDONED` trace never appears | ai-service log: `trace ... not stored` (backend down or wrong token). The sweep runs only with `AGENT_ENGINE=langgraph` |

## 6. Limits

- One ai-service process. "Being answered right now" is kept in its memory; two processes on one SQLite file would need a lock in the database.
- Reloading the chat page starts a new chat, so an open question is lost there and becomes `ABANDONED`.
- Each answer gets its own spend cap (`AGENT_REQUEST_CAP_USD`), so one conversation can cost up to three times the cap: the first run and two answers. The daily caps ([security.md](security.md), section 5) count all of it. Over a daily cap an answer is served by the rules with the new budget, and the question is closed.
- The budget is the only thing the agent asks about.
