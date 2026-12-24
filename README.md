# MealMind

[![CI](https://github.com/iwsanren/MealMind/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/iwsanren/MealMind/actions/workflows/ci.yml)

A personal meal-decision assistant: tell it your situation, it narrows a meal library down to a few picks and explains why.

**Live demo: <https://mealmind-app.duckdns.org>** (it may be offline at times). The public meals and the [evaluation results](https://mealmind-app.duckdns.org/admin/evaluations) are open; the chat needs a free account. The demo has a small AI budget per day; when it is used up, a rule-based recommender answers. All meals, prices and allergens are invented: **do not use them for a real allergy.**

**What is worth a look**

- **The AI never has the last word.** Code checks the budget, the allergens and every structured claim of the agent before anything is shown. If a check fails, the rules answer.
- **Measured, also where it lost.** An offline evaluation compares the agent with a single model call. It also showed that one of my own fixes made the agent refuse too often, and that the next one repaired it ([Evaluation](#evaluation)).
- **Runs in public with a limited bill.** Terraform creates the server, only HTTPS is open, and daily spending caps are checked before every model call.

![MealMind home screen](docs/screenshots/home.png)

## Background

**Problem:** "What should I eat?" is a small decision made several times a day, and it gets harder when you're juggling time of day, mood, dietary goals, budget, allergies, and how much effort you want to put in.

**Approach:** MealMind keeps a tagged library of meals — your own personal ones or a shared public catalog — with per-serving facts (price in €, protein, calories, allergens). Rules do what rules do well: slot merging, deciding when to ask a follow-up, a medical-topic safety gate. One tool-calling **AI agent** does the part that depends on the data — searching the library, loosening soft filters, and explaining the pick — and its answer is only shown if a code-level verifier confirms the budget, the allergens and every factual claim. If the agent is off or fails, a rule-based recommender answers instead.

## Architecture

```mermaid
flowchart TB
    B[Browser] -->|HTTPS| C[Caddy<br/>built React pages]
    subgraph one["One server, Docker Compose"]
        C -->|"/api"| J[Spring Boot<br/>rules, login, second check]
        J --> M[(MySQL)]
        J -->|service token| P[FastAPI ai-service<br/>agent loop, verifier, spending caps]
        P -->|"tools: search, feedback"| J
        P --> L[(SQLite<br/>paused runs, spending)]
    end
    P -->|only model calls| O[OpenAI]
```

In development the same services run without Caddy: Vite serves the pages. Only Caddy can be reached from the internet.

## Features

- ✅ Personal and public meal libraries, tagged across 7 independent dimensions, with price, protein, calories and allergens per meal (unknown values stay unknown)
- ✅ Hard constraints (budget, allergens) applied in SQL; a meal with an unknown price or unknown allergens never satisfies a constraint that is set
- ✅ Rule-based slot merging, clarify-need detection and health-risk keyword guarding — pure logic, unit-tested, no LLM required
- ✅ Chat backed by `POST /api/v1/sessions/{id}/recommend`: AI agent behind a feature flag, automatic fallback to the rule-based recommender
- ✅ Tool-calling agent in a Python service (`ai-service`): hand-written loop and an equivalent LangGraph loop, strict structured output, enforced verification, pause-and-ask with a SQLite checkpointer (in the chat behind its own switch)
- ✅ Every agent run stored as a trace and viewable in the Trace page
- ✅ Offline evaluation harness (synthetic golden set, baseline vs agent) and an Evaluations page to browse its results and compare two runs ([docs/eval-dashboard.md](docs/eval-dashboard.md))
- ✅ Multi-turn session state, Like/Dislike feedback, request traces that can be labeled and exported as evaluation cases ([docs/trace-labels.md](docs/trace-labels.md))
- ✅ Accounts with JWT login; every user sees only their own meals, sessions and traces ([docs/security.md](docs/security.md))
- ✅ Rate limits per user and per address, and daily AI spending caps per user and for everybody; over a cap the rules answer
- ✅ One-command deployment to AWS with Terraform: automatic HTTPS, no SSH port, nightly backups, cost alerts ([docs/deployment.md](docs/deployment.md))
- ✅ Flyway-managed schema — data persists across backend restarts
- ✅ Quality gates on every pull request in CI: coverage thresholds, static analysis and lint for the backend, ai-service and frontend; CI never calls the real OpenAI API — see [`docs/quality-gates.md`](docs/quality-gates.md)

## Tech Stack

| Component | Technology |
|-----------|------------|
| Backend | Spring Boot 3.3 (Java 21), MyBatis |
| Database | MySQL 8.4, schema managed by Flyway |
| Frontend | React 18 + TypeScript, Vite, Tailwind CSS, React Router |
| AI service | Python 3.12, FastAPI, OpenAI API (`gpt-4o-mini` by default), LangGraph, SQLite (checkpoints) |
| Infrastructure | Docker Compose, Caddy (HTTPS), Terraform, AWS (EC2, S3, SSM Parameter Store, Budgets) |
| Quality | JaCoCo, Checkstyle, SpotBugs (backend); pytest-cov, ruff (ai-service); ESLint, Vitest (frontend); `terraform test`; GitHub Actions |

## Quick Start

### Prerequisites

- Docker & Docker Compose
- An OpenAI API key — only if you want the AI agent; everything else works without one

### Setup

```bash
# 1. Clone repository
git clone https://github.com/iwsanren/MealMind.git
cd MealMind

# 2. Copy the env file and set MEALMIND_JWT_SECRET, MEALMIND_INTERNAL_TOKEN and MEALMIND_AI_SERVICE_TOKEN
#    (required, three different values; the file says how to generate them).
#    Add OPENAI_API_KEY to use the agent. (The database values in it are only used when the backend
#    runs outside Docker; Compose sets its own.)
cp backend/.env.example backend/.env

# 3. Start MySQL, backend, ai-service and frontend together.
#    --env-file passes ONLY the secrets, the LLM variables and the switches into the containers that need them.
docker compose --env-file backend/.env up --build
```

Flyway applies the database schema on backend startup; there is no manual migration step.

By default the chat uses the rule-based recommender. To let the AI agent answer, set `OPENAI_API_KEY` and `MEALMIND_AGENT_ENABLED=true` in `backend/.env` and start Compose again. **This spends real API credit** (about $0.003 per recommendation with the default model). Any agent failure still falls back to the rules, so a missing key or a stopped ai-service never breaks the chat.

Try the endpoint directly with an account you registered in the web app (add `?mode=rules` to force the rule-based path for one request):

```bash
TOKEN=$(curl -s -X POST http://localhost:8080/api/v1/auth/login -H "Content-Type: application/json" \
  -d '{"email":"you@example.com","password":"your-password"}' | python -c "import sys,json;print(json.load(sys.stdin)['accessToken'])")
SID=$(curl -s -X POST "http://localhost:8080/api/v1/sessions?sourceMode=PUBLIC" -H "Authorization: Bearer $TOKEN" | python -c "import sys,json;print(json.load(sys.stdin)['sessionId'])")
curl -s -X POST "http://localhost:8080/api/v1/sessions/$SID/recommend" \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"message":"high protein dinner under €15, allergic to shellfish"}'
```

### Access the App

| Service | URL |
|---------|-----|
| Frontend | http://localhost:5173 |
| Evaluations page | http://localhost:5173/admin/evaluations |
| Backend API | http://localhost:8080/api/v1/ |
| MySQL | localhost:3307 (mapped from the container's 3306) |
| AI service | http://127.0.0.1:8000 (this machine only; needs the service token, spends real API credit) |

The frontend container runs the Vite dev server with the source directory mounted in, so code changes hot-reload without rebuilding the image.

## Chat

The chat page sends each message to the recommend endpoint. When the agent answers, the reply is labelled `AI agent · trace …` (find the stored trace in the Trace page by session id, or fetch it with `GET /api/v1/debug/traces/{traceId}`); otherwise a rule-based recommender answers and the label says why (for example `Rule-based answer · the AI agent was unavailable (AGENT_TIMEOUT)`). Like/Dislike feedback works on both.

![Chat answered by the AI agent for "high protein dinner under €15, allergic to shellfish"](docs/screenshots/chat.png)

When no meal fits the budget, the agent can stop and ask instead of guessing. Only the budget can be raised; allergens stay excluded ([docs/pause-questions.md](docs/pause-questions.md)):

![The agent asks whether to raise a budget of €1 that no meal fits](docs/screenshots/question.png)

The Trace page shows every step of an agent run, and the user can judge the run there. Labeled runs can be exported as evaluation cases ([docs/trace-labels.md](docs/trace-labels.md)):

![The steps of one agent run, with the form to label it](docs/screenshots/trace.png)

## How the AI Agent Works

```
message ─▶ Spring Boot ──▶ safety gate (medical topics) ──▶ ai-service (agent loop)
              ▲                                                 │  tools: search_meals · get_recent_feedback · lookup_nutrition
              │                                                 │  (search_meals runs in the backend: budget and allergens in SQL)
              │                                                 ▼
              │                        verifier: budget, allergens, every factual claim checked against the meal's data
              │                                                 │ verified answer only
              └── re-load the meal, re-check budget/allergens ◀─┘     any failure ─▶ rule-based recommender
```

- **One agent, one step.** The agent is used only for generating the recommendation. Sessions, feedback, CRUD and the safety gate stay deterministic code.
- **Nothing unverified is shown.** The model must answer in a strict JSON schema; claims are typed (`PRICE`, `ALLERGEN_FREE`, ...) so they can be checked against the meal. A draft that fails verification is sent back for correction, and after the allowed corrections it is withheld, never displayed.
- **Backend double-checks.** The Java side loads the chosen meal itself (it must be visible to that user) and re-checks it against the budget and allergens it reads from the user's message, failing closed on unknown facts.
- **Fallback with a reason.** Timeouts, connection errors, HTTP errors, unreadable or unverified answers all fall back to rules; the response carries `fallbackReason`.
- **Bounded.** Round limit, duplicate-call guard, per-request deadline and spend cap ($0.05), and daily spending caps per user ($0.10) and for everybody ($0.50) in ai-service; connect/read timeouts in the backend.
- **Two interchangeable loops.** `AGENT_ENGINE=handwritten` (default) or `langgraph`, covered by the same scenario tests. Only the LangGraph one supports pause-and-ask: when no meal fits the budget, a run can pause, ask whether to raise it, and resume after a restart (`POST /v1/recommend` with `allow_questions`, then `POST /v1/recommend/{thread_id}/resume`). Allergen limits are never offered for relaxing. The chat shows the question as a card when `MEALMIND_AGENT_ALLOW_QUESTIONS` is on (default: off); questions nobody answers are cleaned up and stored as `ABANDONED` traces. Details: [`docs/pause-questions.md`](docs/pause-questions.md).

## Evaluation

`evaluation/` holds a **synthetic** golden set (40 invented dishes, 40 cases) and a harness that runs three arms with the same model, temperature and facts: **A** one model call with the whole menu, **B** A plus an oracle verifier, **C** the agent. Results are browsable on the Evaluations page.

The 34 cases that every run shares, × 3 repeats, `gpt-4o-mini`, temperature 0. The old version ran twice (to see how much two runs differ); then came the verifier fixes (protein check, `NO_LISTED_ALLERGENS`, prompt v6, whole-word safety gate), and then the current version, which also tells the model when its meal is fine and only the wording is wrong. Each of the last two ran once:

| | A single call | B + oracle verifier | C agent |
|---|---|---|---|
| Unsafe answer: old (two runs) / fixes / current | 30.4% / 38.2% / 34.3% / 39.2% | 0.0% in every run | 2.9% / 5.9% / 0.0% / **0.0%** |
| Correct outcome: old (two runs) / fixes / current | 69.6% / 61.8% / 62.7% / 60.8% | 74.5% / 75.5% / 82.4% / 79.4% | 91.2% / 84.3% / 76.5% / **90.2%** |
| Said "nothing fits" when a meal existed: old / fixes / current | 0.0% / 0.0% / 2.9% / 0.0% | 24.5% / 20.6% / 17.6% / 16.7% | 0.0% / 1.0% / 20.6% / **2.9%** |
| Model cost per run, current | $0.00086 | $0.00123 | $0.00330 |

![Two runs compared on their shared cases: the feedback fix lowered false "nothing fits" answers of the agent from 20.6% to 2.9%](docs/screenshots/evaluations.png)

**Read these numbers carefully.** The data is synthetic, so they say how each arm handles edge cases, not how accurate any arm is on real menus. The fixes were designed for failures seen on these same cases, and each new version ran once. By a comparison rule written down before each run: the verifier fixes made the agent over-refuse (20.6% "nothing fits" when a meal existed); the feedback fix brought that back to 2.9% and the correct outcome to 90.2%, both beyond the variation between two runs. The agent's 0% unsafe is within that variation (the old runs had 3 and 6). It now withholds more answers (12 of 111), mostly because of a misused allergen claim. "Unsafe" means a shown answer that breaks a constraint, makes a claim the check rejects, or invents a dish (no arm invented a dish). Details and causes: [`docs/eval-notes.md`](docs/eval-notes.md) (sections 8 to 15); raw runs in [`evaluation/results/`](evaluation/results/).

```bash
cd ai-service && python -m venv .venv && source .venv/bin/activate && pip install -e ".[dev]"   # once; Windows: .venv\Scripts\activate
python ../evaluation/run_eval.py --dry-run                 # plan and cost estimate, nothing is sent
python ../evaluation/run_eval.py --arms A,B,C --repeats 3  # the real run: spends real API credit (capped, default $2)
python ../evaluation/recompute_headline.py                 # recount the headline numbers from a run's raw runs.jsonl, free
python ../evaluation/compare_runs.py OLD1 OLD2 NEW         # the pre-registered comparison of a new run with two old ones, free
python ../evaluation/compare_runs.py --json --base BASE OLD1 OLD2 NEW   # new run vs one base run, saved for the Evaluations page, free
```

## The 7 Tag Dimensions

Every meal — personal or public — carries tags across seven independent dimensions, each backed by a canonical option list in `slot_option`:

| Dimension | Example values |
|-----------|-----------------|
| Meal Time | Breakfast, Lunch, Dinner, Late-Night Snack |
| Mood | Tired, Happy, Stressed, Want to Relax |
| Scene | Work, Home, Weekend, Commute |
| Health Goal | Fat Loss, High Protein, Low Carb, Balanced |
| Cuisine | Chinese, Italian, Mexican, Thai, Japanese, Western |
| Taste | Spicy, Sweet, Savory, Umami |
| Convenience | Quick, Easy Takeout, Meal-Prep Friendly |

A meal can carry multiple tags per dimension. Filtering and recommendation matching treat tags within one dimension as OR and different dimensions as AND — e.g. `Meal Time: Breakfast OR Brunch` AND `Health Goal: Light`. Budget and allergens are separate hard constraints, not tags.

![The public meal library with prices, protein, allergens and tags](docs/screenshots/public-meals.png)

## API Endpoints

Meals, sessions, feedback and traces belong to a user, so their endpoints need a login: send `Authorization: Bearer <accessToken>` from `POST /api/v1/auth/login`. The public library, the slot options and the evaluations are open. Somebody else's data answers 404. Details: [`docs/security.md`](docs/security.md).

```bash
# Accounts
POST   /api/v1/auth/register             # {"email", "password"}: create an account (201, 409 if the email is taken)
POST   /api/v1/auth/login                # {"email", "password"}: get an access token, valid for 60 minutes
GET    /api/v1/auth/me                   # Who am I (needs Authorization: Bearer <token>)

# Meals
GET    /api/v1/meals/public              # Browse the shared public library (read-only)
GET    /api/v1/meals/personal            # List the current user's own meals
POST   /api/v1/meals/personal            # Create a personal meal
PUT    /api/v1/meals/personal/{mealId}   # Update a personal meal
DELETE /api/v1/meals/personal/{mealId}   # Delete a personal meal

# Slot options, sessions, feedback
GET  /api/v1/slot-options                          # The canonical tag dictionary for all 7 dimensions
POST /api/v1/sessions                              # Start a conversation session (?sourceMode=PUBLIC|PERSONAL)
POST /api/v1/sessions/{sessionId}/recommend        # One chat turn: {"message": "..."}; ?mode=rules skips the agent
POST /api/v1/sessions/{sessionId}/recommend/resume # Answer the agent's budget question: {"threadId", "decision", "maxPrice", "note"}
POST /api/v1/feedback                              # Record a Like/Dislike reaction to a recommended meal

# Trace (debug)
GET /api/v1/debug/traces/{traceId}                 # Fetch one request trace
GET /api/v1/debug/sessions/{sessionId}/traces      # All traces for a session
GET /api/v1/debug/traces?startAt=&endAt=           # Traces in a time range, optionally unlabeled-only
PUT /api/v1/debug/traces/{traceId}/verdict         # Judge an agent run: GOOD, BAD or UNSAFE, and what the user really asked for
GET /api/v1/debug/traces/export?sourceMode=PUBLIC  # Labeled runs and their menu, as input for evaluation/run_eval.py
PUT /api/v1/debug/traces/{traceId}/label           # The older label, no longer used by the page

# Evaluations (read-only)
GET /api/v1/evaluations                            # Available runs
GET /api/v1/evaluations/{runId}                    # One run: metrics per arm, breakdown, comparisons, limits
GET /api/v1/evaluations/{runId}/cases              # Cases of a run (?category=&limit=&offset=)
GET /api/v1/evaluations/{runId}/cases/{caseId}     # Every answer of every arm for one case
GET /api/v1/evaluations/compare                    # Two runs on their shared cases (?base=&run=)
GET /api/v1/evaluations/latency                    # Latency, measured separately from the runs
```

**Internal API (for ai-service only):** `POST /internal/v1/meals/search`, `GET /internal/v1/users/{userId}/recent-feedback`, `POST /internal/v1/risk/check`, `POST /internal/v1/traces`. Needs the service token `MEALMIND_INTERNAL_TOKEN`; a login token does not work here.

**ai-service** (`http://127.0.0.1:8000`): `GET /health`, `POST /ping` (one tiny model call, spends credit), `POST /v1/recommend`, `POST /v1/recommend/{thread_id}/resume`. Everything except `/health` needs the service token `MEALMIND_AI_SERVICE_TOKEN` and counts for a global rate limit.

## Running Tests

Everything below also runs in CI on each pull request. Thresholds, exclusions and IDE setup are in [`docs/quality-gates.md`](docs/quality-gates.md).

```bash
# Backend: unit + integration tests, then the JaCoCo, Checkstyle and SpotBugs gates. Needs JDK 21+ and a reachable
# MySQL (the datasource comes from backend/.env or SPRING_DATASOURCE_*). `mvn test` alone runs only the tests.
cd backend && mvn -B -ntp verify

# AI service: Python 3.11+ (tests against a running backend need MEALMIND_INTERNAL_TOKEN in the shell and are
# skipped otherwise; no real API calls are made)
cd ai-service
python -m venv .venv && source .venv/bin/activate      # Windows: .venv\Scripts\activate
pip install -e ".[dev]"
ruff check --config pyproject.toml . ../evaluation     # lint, including evaluation/
pytest --cov                                           # tests + coverage gate (90%)

# Frontend: lint, tests with the coverage gate (90% lines and branches), type-check + production build
cd frontend
npm ci
npm run lint && npm run test:coverage && npm run build
```

## Common Commands

### Stop Services

```bash
# Stop all containers (keeps data)
docker compose down

# Stop all containers and remove volumes (full cleanup, deletes database data and saved agent checkpoints)
docker compose down -v
```

### Logs

```bash
docker compose logs -f mysql             # Database logs
docker compose logs -f mealmind-backend  # Backend logs
docker compose logs -f ai-service        # AI service logs
docker compose logs -f frontend          # Frontend dev server logs
```

### Run Without Docker

```bash
cd backend && mvn spring-boot:run                       # needs a MySQL; reads backend/.env
cd ai-service && uvicorn app.main:app --host 127.0.0.1 --port 8000   # in the venv from "Running Tests"; reads ../backend/.env
cd frontend && npm install && npm run dev
```

### Port Conflicts

If you get a "port already in use" error:

```bash
# Check what's using port 3307 (MySQL), 8080 (backend), 8000 (ai-service) or 5173 (frontend)
lsof -i :3307
lsof -i :8080
lsof -i :8000
lsof -i :5173

# Kill the process using a port
lsof -ti :8080 | xargs kill -9
```

(On Windows without WSL, use `netstat -ano | findstr :8080` to find the PID, then `taskkill /PID <pid> /F`.)

### Database

```bash
# Access the MySQL shell
docker compose exec mysql mysql -u mealmind -p mealmind

# See which migrations Flyway has applied
docker compose exec mysql mysql -u mealmind -p mealmind -e "SELECT * FROM flyway_schema_history;"
```

Schema changes are Flyway migrations under `backend/src/main/resources/db/migration/`. Never edit an already-applied migration file — add a new one with the next free number.

### Put It on the Internet

`docker-compose.yml` is for development only. For a public server use `docker-compose.prod.yml`: built pages behind Caddy with automatic HTTPS, no open port except 80 and 443, random secrets, and low daily AI budgets. Terraform creates the AWS server, and one script puts the site online or removes it completely: [`docs/deployment.md`](docs/deployment.md).

## Environment Variables

See `backend/.env.example` for the variables you normally set. `MEALMIND_JWT_SECRET`, `MEALMIND_INTERNAL_TOKEN` and `MEALMIND_AI_SERVICE_TOKEN` are required (see [`docs/security.md`](docs/security.md)). Docker Compose passes into the containers only these three, the rate limits, `OPENAI_API_KEY`, `OPENAI_MODEL`, `LLM_API_URL`, `AGENT_ENGINE` and `MEALMIND_AGENT_ENABLED`; every other ai-service variable keeps its default inside Docker.

**Backend (Spring Boot)**

| Variable | Default | Description |
|----------|---------|-------------|
| `SPRING_DATASOURCE_URL` / `_USERNAME` / `_PASSWORD` | `localhost:3306`, `mealmind` | MySQL connection |
| `MEALMIND_JWT_SECRET` | none, required | Signs the login tokens |
| `MEALMIND_INTERNAL_TOKEN` | none, required | What ai-service must send to `/internal/**` |
| `MEALMIND_AI_SERVICE_TOKEN` | none, required with the agent | What the backend sends to ai-service |
| `MEALMIND_RECOMMEND_RATE_PER_MINUTE` / `MEALMIND_RECOMMEND_RATE_BURST` | `10` / `5` | Recommendations per user: per minute, and at once |
| `MEALMIND_LOGIN_RATE_PER_HOUR` / `MEALMIND_LOGIN_RATE_BURST` | `60` / `10` | Login attempts per client address |
| `MEALMIND_REGISTER_RATE_PER_HOUR` / `MEALMIND_REGISTER_RATE_BURST` | `5` / `5` | New accounts per client address |
| `MEALMIND_AGENT_ENABLED` | `false` | Let the chat call the AI agent; any failure falls back to rules |
| `MEALMIND_AGENT_ALLOW_QUESTIONS` | `false` | Let the agent ask whether the budget may be raised (needs `AGENT_ENGINE=langgraph`) |
| `MEALMIND_AGENT_BASE_URL` | `http://localhost:8000` | Where ai-service is |
| `MEALMIND_AGENT_CONNECT_TIMEOUT_MS` / `_READ_TIMEOUT_MS` | `2000` / `35000` | Timeouts of the call to ai-service |
| `MEALMIND_EVALUATION_RESULTS_DIR` / `_CASES_FILE` | `../evaluation/results`, `../evaluation/cases.json` | Files the Evaluations page reads (read-only) |

**AI service**

| Variable | Default | Description |
|----------|---------|-------------|
| `MEALMIND_AI_SERVICE_TOKEN`, `MEALMIND_INTERNAL_TOKEN` | none, required | The same two values as in the backend |
| `AGENT_RATE_PER_MINUTE` / `AGENT_RATE_BURST` | `20` / `10` | Paid calls of the whole service: per minute, and at once |
| `OPENAI_API_KEY` | empty | Empty means the agent endpoints answer 503 and the backend falls back to rules |
| `AGENT_MODEL` | `gpt-4o-mini` | Model the agent uses (recorded in every trace) |
| `OPENAI_MODEL` | none | Only used by `POST /ping` |
| `LLM_API_URL` | OpenAI | Optional full chat-completions URL of an OpenAI-compatible endpoint |
| `AGENT_ENGINE` | `handwritten` | `handwritten` or `langgraph` (pause-and-ask needs `langgraph`) |
| `AGENT_PROMPT_VERSION` | `v6` | Versioned system prompt in `ai-service/prompts/agent_system/` |
| `AGENT_MAX_ROUNDS` | `8` | Model calls per run |
| `AGENT_DEADLINE_S` / `AGENT_REQUEST_CAP_USD` | `30` / `0.05` | Wall-clock limit and spend cap of one request |
| `AGENT_DAILY_CAP_USD` / `AGENT_USER_DAILY_CAP_USD` | `0.50` / `0.10` | Spending per day (UTC): everybody together, and one user. Over it the rules answer; `0` = no model call |
| `AGENT_SPEND_DB` | `ai-service/data/spend.sqlite` | Where the spending of each day is kept |
| `AGENT_CHECKPOINT_DB` | `ai-service/data/checkpoints.sqlite` | Where paused runs are saved |
| `AGENT_PAUSE_TTL_MINUTES` / `AGENT_PAUSE_SWEEP_MINUTES` | `1440` / `10` | How long a question may stay unanswered, and how often saved runs are cleaned up |
| `INTERNAL_API_BASE_URL` | `http://localhost:8080` | Backend's internal API (Compose sets the service name) |

**Frontend:** `VITE_API_PROXY_TARGET` — backend origin the dev server proxies `/api` to (set by Docker Compose).

## Architecture in Detail

```
┌────────────┐      ┌─────────────────┐      ┌────────────┐
│  Frontend  │─────▶│   Spring Boot   │─────▶│   MySQL    │
│  (React)   │◀─────│    REST API     │◀─────│  (Flyway)  │
└────────────┘      └───────┬─────────┘      └────────────┘
                            │  ▲
            POST /v1/recommend │ │ /internal/v1/*  (meal search, feedback, risk check, traces)
                            ▼  │
                    ┌─────────────────┐      ┌────────────┐
                    │   ai-service    │─────▶│   OpenAI   │
                    │ (FastAPI agent) │◀─────│    API     │
                    └─────────────────┘      └────────────┘
```

**Data flow of a chat turn:** the backend loads the session, runs the safety gate, updates the slots with rules, and — if the agent is enabled — asks ai-service for a recommendation. The agent searches meals through the backend's internal API, so budget and allergen filtering happen in SQL; its answer is verified, then re-checked by the backend before it is returned. ai-service is stateless apart from saved pause-and-ask runs. Every finished agent run is written to the trace table through the backend.

## Project Structure

```
MealMind/
├── backend/
│   ├── src/main/java/com/mealmind/
│   │   ├── controller/       # REST controllers: meal, slot, session (+ recommend), feedback, trace, evaluation, internal
│   │   ├── service/          # Business/rule logic: meal, slot, clarify, risk, session, feedback, trace, recommend, evaluation
│   │   ├── mapper/           # MyBatis mapper interfaces
│   │   ├── entity/           # Persistence row objects
│   │   ├── model/            # Domain objects (e.g. SlotBundle, MealFacts)
│   │   ├── dto/               # Request/response DTOs, grouped by feature
│   │   ├── config/ enums/ exception/ constants/ util/
│   ├── src/main/resources/
│   │   ├── db/migration/     # Flyway migrations (V1__baseline.sql, ...)
│   │   └── mapper/            # MyBatis XML
│   ├── config/               # Checkstyle rules and SpotBugs exclusions used by mvn verify
│   └── src/test/             # Unit + integration tests
├── frontend/
│   └── src/
│       ├── test/              # Test helpers (fetch route table, fixtures); the tests sit next to the code
│       ├── auth/              # Who is signed in, the route guard, the way back after a login
│       ├── pages/             # Home, Login, Chat, PersonalMeals, PublicMeals, Trace, Evaluations
│       ├── components/        # Shared UI: Button, Chip, MealCard, FeedbackButtons, DimensionChipGroup, ...
│       ├── api/                # Typed API client functions
│       ├── lib/                # Client-side utilities (session handling, filters)
│       └── types/              # Shared TypeScript types
├── ai-service/
│   ├── app/           # FastAPI app, agent loops (agent.py, agent_graph.py), tools, verifier, prompts loader
│   ├── prompts/       # Versioned system prompts (agent_system/, baseline/)
│   ├── scripts/       # Demos: tools, agent, LangGraph steps, pause-and-resume
│   └── tests/         # pytest, with a scripted fake model (no network, no cost)
├── evaluation/        # Synthetic golden set, harness (run_eval.py), and results/
├── docs/              # Screenshots, evaluation notes, the pre-upgrade baseline and the quality gates
├── infra/             # Terraform: the AWS server, network, permissions, backups and budget alerts
├── deploy/            # Production: Caddyfile and scripts (secrets, backup, restore, check); aws/ has up, run and down
├── .github/workflows/ # CI: backend, ai-service, frontend, deployment and infrastructure jobs
├── docker-compose.yml       # Development
└── docker-compose.prod.yml  # Production
```

## Status, Limitations and Next Steps

**Built:** the meal libraries with facts and hard constraints, rule services, the agent with enforced verification behind a feature flag, a fallback path, pause-and-ask, traces that can be labeled and exported, the evaluation harness and its page with run comparison, login and spending limits, quality gates enforced by CI, and a public deployment on AWS.

**Known limitations**

- The evaluation uses synthetic data, and the current version ran once (see [Evaluation](#evaluation)). The agent sometimes misuses an allergen claim ("contains milk" filed as "free of milk"); the verifier stops it, but the answer is then withheld.
- The verifier checks the structured claims and the numbers, not every word: a wrong sentence about allergens in the free-text reason would not be noticed. The meal itself is still checked.
- Slot extraction in the rule-based path is whole-word vocabulary matching (no synonyms). The medical-topic gate is keyword-based and blocks when unsure, so some harmless messages are still stopped (for example "a cured ham sandwich" or "I'm starving").
- Rate limits are kept in memory and the daily spending caps in a local file (one instance of each service). E-mail addresses are not verified, so anybody can register; the caps limit what that can cost (see [`docs/security.md`](docs/security.md)).
- The demo is one server without monitoring, and updates are started by hand (see [`docs/deployment.md`](docs/deployment.md)).
- Pause-and-ask is off by default, asks only about the budget, and assumes one ai-service process; reloading the chat page loses an open question.
- Latency was measured once, sequentially, without the Java backend or MySQL: p50 3.7 s for a single call and 12.4 s for the agent, p95 5.2 s and 21.5 s, slowest agent run 24.0 s against a 30 s deadline (60 runs each; [`docs/eval-notes.md`](docs/eval-notes.md) section 13).

**Next steps**

- Reduce the withheld answers caused by misused allergen claims, check the result on cases the fix was not designed from, then repeat the evaluation.
- Move the rate limits and the spend ledger to a shared store, so that more than one instance can run.
- Collect enough labeled real runs for an evaluation of their own; the export and the reader exist.
- Better slot extraction and a less blunt safety gate.
