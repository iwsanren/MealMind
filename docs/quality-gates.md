# Quality gates

What is checked automatically in this repository, how strict it is, how to run it on your machine and in your IDE, and the one rule for changing it: **a threshold only goes up, never down.**

The numbers were measured on 2026-12-23 (Windows 11, JDK 21, Python 3.12, Node 22). The state *before* the gates existed is recorded in [`baseline-before-upgrade.md`](baseline-before-upgrade.md).

## 1. At a glance

| Part | Gate | Fails when | Before (baseline) | Now |
|---|---|---|---|---|
| Backend | Tests | any test fails | 173 tests | 484 tests (2 skipped on Windows) |
| Backend | JaCoCo | line coverage < 90% or branch coverage < 80% | 91.6% / 77.7% (no exclusions) | 97.1% / 92.4% |
| Backend | Checkstyle 14.5.0 | any violation | 36 violations when the gate was added | 0 |
| Backend | SpotBugs 4.9.8.5 | any finding at medium priority or above | 148 findings | 0 (see [exclusions](#3-what-is-excluded-and-why)) |
| ai-service | Tests | any test fails | 251 passed, 14 skipped | 580 passed, 14 skipped |
| ai-service | pytest-cov | combined line and branch coverage of `app/` < 90% | 96.5% lines, 91.2% branches | 97.2% combined (97.9% lines, 94.3% branches) |
| ai-service | ruff | any finding | not used | 0 (15 fixed when the gate was added) |
| Frontend | Tests | any test fails | no tests | 340 tests in 33 files |
| Frontend | Vitest coverage | line coverage < 90% or branch coverage < 90% | none | 99.5% / 97.4% |
| Frontend | ESLint | any error **or warning** (`--max-warnings 0`) | oxlint: 0 errors, 6 warnings | 0 / 0 |
| Frontend | TypeScript | a type error (`tsc -b` is part of `npm run build`) | passed | passes |

Every gate is a command that exits with a non-zero status when it is not met, so a pull request cannot show a green check with a gate broken. The same commands run locally and in CI.

Two notes on reading the coverage numbers:

- **ai-service has one number, not two.** With branch coverage switched on, coverage.py reports a single combined figure (covered lines plus covered branches over lines plus branches). The gate is on that figure.
- **Windows is slightly lower than CI.** Two backend tests (symbolic-link safety checks in `FileEvaluationRunSourceTest`) are skipped on Windows because links need extra rights there, and they run on Linux in CI. Local backend numbers can therefore be a little lower than CI's.

## 2. The gates, part by part

### 2.1 Backend (`backend/`)

All three checks are bound to the Maven `verify` phase, so `mvn test` stays quick and `mvn verify` runs everything. They run in this order: Checkstyle, JaCoCo, SpotBugs (fastest first).

**JaCoCo 0.8.14** (coverage). Thresholds are Maven properties in [`pom.xml`](../backend/pom.xml): `jacoco.line.min` (0.90) and `jacoco.branch.min` (0.80), checked on the whole bundle. Left out of the measurement: `dto`, `entity` (data carriers and row mappings), `config` (Spring wiring) and `MealMindApplication` (only `main`). Baseline for comparison: 91.6% lines and 77.7% branches without any exclusion; after the exclusions and the tests added in MM-A2: 94.9% and 89.3%.

**Checkstyle 14.5.0** (code rules, main sources only). Rules in [`checkstyle.xml`](../backend/config/checkstyle/checkstyle.xml), deliberately short: no tabs, lines of at most 120 characters (imports, packages and URLs are exempt), no star or unused or duplicate imports, no empty `catch` block, `equals` and `hashCode` together, braces on every `if`, and the usual Java naming rules. Constants must be `UPPER_SNAKE_CASE`, with one exception: a constant named exactly `log` is allowed. Every violation fails the build.

**SpotBugs 4.9.8.5** (bug patterns, effort Max, threshold Medium). The version is the newest one that runs on Maven 3.8.1; 4.10.x needs 3.8.9. Exclusions live in [`exclude.xml`](../backend/config/spotbugs/exclude.xml) (see section 3).

### 2.2 ai-service (`ai-service/`)

**pytest and pytest-cov.** Settings are in [`pyproject.toml`](../ai-service/pyproject.toml): `source = ["app"]`, branch coverage on, `fail_under = 90`. Plain `pytest` does not measure coverage (it stays fast); `pytest --cov` does, and CI uses that.

**ruff** with an explicit rule set: `E4`, `E7`, `E9` (the basic error classes), `F` (pyflakes), `I` (import order) and `B` (bugbear). It is explicit because ruff 0.17's built-in default set is far wider and changes between releases; the version is pinned to `>=0.17,<0.18` for the same reason. `Depends(...)` in a default argument is allowed (it is FastAPI's normal style). Ruff checks `ai-service/` **and** `evaluation/`.

**Tests cannot call the real OpenAI API.** Two fixtures in [`tests/conftest.py`](../ai-service/tests/conftest.py) apply to every test:

- every connection to a non-loopback address, and every DNS lookup of one, fails with an `OSError("blocked: ...")` (loopback stays open for the event loop and the localhost probe in the parity tests);
- `Settings` does not read `backend/.env`, which on a developer machine holds a real key.

`tests/test_network_guard.py` proves both guards work.

### 2.3 Frontend (`frontend/`)

**ESLint 9** with a flat config ([`eslint.config.js`](../frontend/eslint.config.js)): the *recommended* presets of ESLint, typescript-eslint, `eslint-plugin-react-hooks` (including the React Compiler rules) and `eslint-plugin-react-refresh`. The goal is to catch real mistakes, not to enforce style. `npm run lint` passes `--max-warnings 0`, so a warning fails the run.

**Vitest 5 with Testing Library**, `jsdom` environment, `fetch` replaced by a small route table (`src/test/mockApi.ts`), no backend needed. Thresholds are in [`vitest.config.ts`](../frontend/vitest.config.ts): lines 90%, branches 90%, measured over all of `src/`. Only `main.tsx`, the test helpers and three pure type files are excluded, and an untested file counts as 0%.

**Build.** `npm run build` runs `tsc -b` (type check, including the tests and the Vitest config) and then `vite build`.

## 3. What is excluded and why

Nothing is excluded to make a number look better. Everything below is a deliberate decision with a reason.

| Excluded | From | Why |
|---|---|---|
| `backend` `dto`, `entity`, `config`, `MealMindApplication` | JaCoCo | Data carriers, row mappings, Spring wiring and `main`: no decisions to test |
| `ai-service/scripts/` | coverage | Demo scripts that call the real OpenAI API; they need a key and cost money, so CI cannot run them |
| `evaluation/` | coverage | Its real-API paths cannot run in CI; its pure logic is already tested through `ai-service/tests/test_evaluation.py`. It **is** checked by ruff |
| `main.tsx`, `src/test/**`, test files, `types/evaluation.ts`, `types/trace.ts`, `types/feedback.ts` | Vitest coverage | Entry point, test helpers, and files that contain only type declarations |

**SpotBugs.** The baseline was 148 findings, 146 of them `EI_EXPOSE_REP` / `EI_EXPOSE_REP2` ("returns or stores a mutable list or map") in 44 classes, plus two null-related ones. [`exclude.xml`](../backend/config/spotbugs/exclude.xml) excludes them by **named class**, never by package wildcard, so a new class is checked until someone reviews it:

- **Data-transfer records (18 classes):** each list is built fresh by whoever creates the record and is only read afterwards.
- **Model and recommend records (7 classes):** the same reasoning; `SlotBundle` even makes its lists immutable, which SpotBugs cannot see.
- **Spring beans and configuration (16 classes):** the flagged fields are injected collaborators (mappers, `ObjectMapper`, other services), shared by design.
- **Two methods in `FileEvaluationRunSource`:** `feasible` returns a `Boolean` on purpose (true, false, or null for "unknown"), and `listRuns` calls `getFileName()` on directory-stream entries, which always have a name.

The reasoning rests on a check of every call site: no code mutates a returned or passed-in collection. **If a caller ever starts doing so, remove that class from `exclude.xml` and copy defensively (`List.copyOf`) in its constructor.**

## 4. Running everything locally (PowerShell)

### Backend

The project needs **JDK 21 or newer** (the CI uses 21). If `JAVA_HOME` points to an older JDK the build fails at compile time with "release version 21 not supported"; set it for the current session:

```powershell
$env:JAVA_HOME = 'C:\path\to\jdk-21'
```

The integration tests need MySQL, with the connection taken from `backend/.env` or `SPRING_DATASOURCE_*`; they roll back with `@Transactional`. To run against a fresh, empty database instead of your development one:

```powershell
docker run -d --name mealmind-test-db -p 3399:3306 -e MYSQL_DATABASE=mealmind -e MYSQL_USER=mealmind -e MYSQL_PASSWORD=test-only -e MYSQL_ROOT_PASSWORD=test-only-root mysql:8.4
```

Wait about 15 seconds for MySQL to start, then:

```powershell
cd backend
$env:SPRING_DATASOURCE_URL = 'jdbc:mysql://127.0.0.1:3399/mealmind?serverTimezone=UTC'
$env:SPRING_DATASOURCE_USERNAME = 'mealmind'
$env:SPRING_DATASOURCE_PASSWORD = 'test-only'
mvn -B -ntp verify
```

```powershell
docker rm -f mealmind-test-db
```

Single gates, without the rest:

```powershell
mvn -B -ntp checkstyle:check@checkstyle
mvn -B -ntp compile spotbugs:check@spotbugs
```

The JaCoCo report is `backend/target/site/jacoco/index.html`; the SpotBugs details are in `backend/target/spotbugsXml.xml`. To see what a stricter threshold would do, override it once: `mvn -B -ntp verify -Djacoco.branch.min=0.9`.

### ai-service

```powershell
cd ai-service
python -m venv .venv
.venv\Scripts\python -m pip install -e ".[dev]"
.venv\Scripts\python -m ruff check --config pyproject.toml . ../evaluation
.venv\Scripts\python -m pytest --cov
```

`--config pyproject.toml` is required: `evaluation/` is outside `ai-service/`, and without it ruff would not find the settings for those files. Run the commands from the `ai-service` folder.

For an HTML coverage report add `--cov-report=html` and open `ai-service/htmlcov/index.html`.

### Frontend

```powershell
cd frontend
npm ci
npm run lint
npm run test:coverage
npm run build
```

`npm test` runs the tests without coverage, `npm run test:watch` re-runs them on every save, and the HTML coverage report is `frontend/coverage/index.html`.

## 5. What CI runs

[`.github/workflows/ci.yml`](../.github/workflows/ci.yml) runs on every pull request, on every push to `main`, and on demand. Five independent jobs run in parallel; a new push to the same branch cancels the run still in progress. Typical times: `backend` about 6 minutes, `ai-service` and `frontend` under a minute each.

| Job | Machine setup | Commands |
|---|---|---|
| `backend` | JDK 21 (Temurin), a MySQL 8.4 service container, `MEALMIND_AGENT_ENABLED=false` | `mvn -B -ntp verify` (tests, JaCoCo, Checkstyle, SpotBugs) |
| `ai-service` | Python 3.12 | `pip install -e ".[dev]"`, `ruff check --config pyproject.toml . ../evaluation`, `pytest --cov` |
| `frontend` | Node 22 | `npm ci`, `npm run lint`, `npm run test:coverage`, `npm run build` |
| `deployment` | Docker, random throwaway secrets, no API key | Builds and starts `docker-compose.prod.yml`, then `deploy/smoke-test.sh --ports` and `deploy/backup.sh` |
| `infrastructure` | Terraform in a container, no AWS account | `terraform fmt -check`, `validate` and `test` with a stand-in for AWS, then `deploy/aws/server/mealmind-test.sh` |

**CI never calls the real OpenAI API.** The workflow uses no repository secrets and sets no API key, and its first `ai-service` step fails the run if a workflow file ever mentions either. On top of that, the ai-service tests block external connections (section 2.2), and the backend keeps the agent switched off.

On failure the `backend` job uploads the test, JaCoCo and SpotBugs reports as an artifact (kept for 7 days).

**Recommended repository setting (done on GitHub, not in the code):** make the five checks required, so a failing gate blocks the merge. In *Settings, Branches* (or *Rules*), add a rule for `main` that requires a pull request and requires the status checks `backend`, `ai-service`, `frontend`, `deployment` and `infrastructure`. The names appear in the list after the workflow has run once.

## 6. Using the same rules in your IDE

The IDE plugins only show the findings while you type; **the Maven, ruff and npm commands above are the source of truth.** A plugin ships its own engine, which may be a different version from the one in the build, so a rare difference is possible.

### IntelliJ IDEA (backend)

- **CheckStyle-IDEA:** *Settings, Tools, Checkstyle*. Pick the newest Checkstyle version the plugin offers (the build uses 14.5.0; old engines cannot parse current Java syntax). Under *Configuration File* add a local file, `backend/config/checkstyle/checkstyle.xml`, and make it active. Set the scope to *Only Java sources (but not tests)* to match Maven.
- **SpotBugs plugin:** *Settings, Tools, SpotBugs*. Set *Analysis effort* to Maximum and *Report threshold* to Medium. On the *Filters* tab add `backend/config/spotbugs/exclude.xml` as an exclude filter. The plugin analyses compiled classes, so build the module first.

### Visual Studio Code

- **ESLint** (`dbaeumer.vscode-eslint`): easiest is to open the `frontend/` folder itself. If you open the repository root instead, add this to `.vscode/settings.json` so the extension finds `frontend/eslint.config.js`:

  ```json
  { "eslint.workingDirectories": [{ "directory": "frontend", "changeProcessCWD": true }] }
  ```

- **Ruff** (`charliermarsh.ruff`): open the `ai-service/` folder itself. The extension then uses `ai-service/pyproject.toml`, exactly like running `ruff check` in that folder. Do **not** open the repository root and point `ruff.configuration` at `ai-service/pyproject.toml`: the relative `src` setting would be resolved from the wrong folder and import-order warnings would not match CI. Files under `evaluation/` are covered by the command line and by CI.

## 7. Changing a threshold or a rule: only up, never down

The gates exist to stop quality from slipping, so they follow one rule: **a threshold only goes up.**

- Never lower a threshold, loosen a rule, delete a test or an assertion, or add an exclusion in order to make a failing run green. Fix the cause: add the missing test, fix the code, or, if a finding is truly a false positive, exclude **that one item** with a written reason (as `exclude.xml` does).
- When a threshold is raised, set it a few points below the measured value, so ordinary changes do not trip it, and record the measured numbers in the pull request.
- If a threshold really has to change for another reason, say why in the pull request and show the numbers before and after.

Where each one lives:

| Gate | Where to change it | Current value |
|---|---|---|
| Backend line / branch coverage | `jacoco.line.min`, `jacoco.branch.min` in [`backend/pom.xml`](../backend/pom.xml) | 0.90 / 0.80 |
| ai-service coverage | `fail_under` in [`ai-service/pyproject.toml`](../ai-service/pyproject.toml) | 90 |
| Frontend coverage | `thresholds` in [`frontend/vitest.config.ts`](../frontend/vitest.config.ts) | lines 90, branches 90 |
| Checkstyle rules | [`backend/config/checkstyle/checkstyle.xml`](../backend/config/checkstyle/checkstyle.xml) | see 2.1 |
| SpotBugs exclusions | [`backend/config/spotbugs/exclude.xml`](../backend/config/spotbugs/exclude.xml) | 41 classes, 2 methods |
| ruff rules | `[tool.ruff]` in [`ai-service/pyproject.toml`](../ai-service/pyproject.toml) | see 2.2 |
| ESLint rules | [`frontend/eslint.config.js`](../frontend/eslint.config.js) | see 2.3 |

## 8. When a gate fails

| What is red | Look at | Reproduce |
|---|---|---|
| `backend` job, tests | the failing test in the log or in the uploaded `surefire-reports` | `mvn -B -ntp verify` in `backend/` |
| `backend`, "Rule violated for bundle" | `target/site/jacoco/index.html`: the classes with the most red | `mvn -B -ntp verify` |
| `backend`, Checkstyle | the log lists `file:line:column message [RuleName]` | `mvn -B -ntp checkstyle:check@checkstyle` |
| `backend`, SpotBugs | the log gives class, method, line and the pattern name; details in `target/spotbugsXml.xml` | `mvn -B -ntp compile spotbugs:check@spotbugs` |
| `ai-service`, ruff | `file:line:col RULE message`; `ruff rule B904` explains a rule | the ruff command in section 4 |
| `ai-service`, coverage | "FAIL Required test coverage of 90% not reached"; the `Missing` column lists the uncovered lines | `pytest --cov` |
| `ai-service`, a test fails only in CI | CI installs the newest allowed dependency versions, your virtualenv may be older | `pip install -U -e ".[dev]"` in a fresh virtualenv |
| `frontend`, lint | `file:line rule-name`; a warning counts as a failure | `npm run lint` |
| `frontend`, coverage | "Coverage for lines (..%) does not meet global threshold"; the HTML report shows uncovered lines | `npm run test:coverage` |
| any job, "blocked: tests may only talk to loopback" | a test tried to leave the machine; the address in the message says where | fix the test, do not disable the guard |
