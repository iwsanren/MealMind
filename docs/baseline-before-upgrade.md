# Baseline before the upgrade

State of the tests, type check, lint, build and coverage **before** any upgrade work. Later quality gates and coverage thresholds are set against these numbers.

Measured on 2026-12-15 at commit `b0a0bb4` (clean working tree). No code, test or configuration file was changed. No paid API was called.

## 1. Summary

| Suite | Result | Line coverage | Branch coverage |
|---|---|---|---|
| backend | 173 tests: 0 failures, 0 errors, 2 skipped | 91.6% (1247/1361) | 77.7% (473/609) |
| ai-service, `app/` | 265 tests: 251 passed, 14 skipped | 96.5% (1182/1225) | 91.2% (279/306) |
| ai-service, `app/` + `scripts/` | same run | 80.0% (1182/1477) | 79.7% (279/350) |
| frontend | type check, lint and build pass; **no tests exist** | not applicable | not applicable |

## 2. Environment

| Item | Value | Note |
|---|---|---|
| OS | Windows 11 | |
| JDK used | Oracle 25.0.1 | The project targets Java 21 and `backend/Dockerfile` uses Temurin 21. No JDK 21 is installed on this machine. |
| Maven | 3.8.1 | |
| MySQL | 8.0.37, native Windows service, port 3306 | The project notes name MySQL 8.4 for the stack. |
| Python | 3.12.7 (`ai-service/.venv`) | |
| pytest / pytest-cov / coverage | 9.1.1 / 7.1.0 / 7.18.0 | `pytest-cov` and `coverage` were installed into `.venv` for this baseline. They are not declared in `pyproject.toml`. |
| Node / npm | 22.14.0 / 10.9.2 | |

**Toolchain warning:** during this run the user-level and machine-level `JAVA_HOME` pointed to **JDK 17**, which cannot build the project (`release version 21 not supported`, fails at compile before any test). `JAVA_HOME` was overridden to JDK 25 for the measurement commands only; the system setting was not changed.

## 3. Backend

Command: `mvn -B -ntp test` in `backend/`. About 20 s. `BUILD SUCCESS`.

- `target/classes` and `target/test-classes` were moved aside first, so all sources were recompiled.
- Skipped (2), both in `FileEvaluationRunSourceTest`, reason "symbolic links are not available here":
  - `aRunFolderThatIsALinkToSomewhereElseIsRefused`
  - `aSummaryFileThatIsALinkToSomewhereElseIsRefused`
- **So the two symlink safety checks are not verified on this machine.**
- JDK 25 prints warnings (dynamic Java agent loading, `sun.misc.Unsafe` use by Byte Buddy 1.14.19). No test failed because of the JDK. `pom.xml` already passes `-Dnet.bytebuddy.experimental=true`.

### Database

- `InternalApiIntegrationTest`, `AgentTraceControllerIntegrationTest` and `MealSearchSqlIntegrationTest` use the **development** database `mealmind`. There is no test profile and no Testcontainers.
- They are `@Transactional`, so rows are rolled back (by design; not checked separately in the database). Auto-increment counters still advance.
- Flyway on startup: schema already at version 4, no migration ran.

### Coverage (JaCoCo 0.8.14, no exclusions)

`jacoco.exec` was 8,716 bytes and the report analyzed 104 classes (103 with some coverage).

| Counter | Covered / total | Percent |
|---|---|---|
| Instruction | 7268 / 7830 | 92.8% |
| Branch | 473 / 609 | 77.7% |
| Line | 1247 / 1361 | 91.6% |
| Complexity | 567 / 717 | 79.1% |
| Method | 385 / 410 | 93.9% |

Per package, under `com.mealmind` (covered / total; "-" means no branches):

| Package | Lines | Branches |
|---|---|---|
| (root) | 1/3 | - |
| config | 2/2 | - |
| controller | 3/11 | - |
| controller.evaluation | 6/7 | - |
| controller.feedback | 3/5 | - |
| controller.internal | 62/64 | 26/32 |
| controller.session | 10/12 | 5/6 |
| controller.slot | 3/4 | - |
| controller.trace | 8/8 | - |
| dto.evaluation | 19/19 | - |
| dto.feedback | 1/1 | - |
| dto.internal | 6/6 | - |
| dto.meal | 12/12 | 1/2 |
| dto.recommend | 3/3 | - |
| dto.session | 0/1 | - |
| dto.trace | 1/1 | - |
| entity | 148/151 | - |
| enums | 28/28 | 5/6 |
| exception | 13/13 | 1/2 |
| model | 45/45 | 17/28 |
| output | 42/43 | 11/14 |
| prompt | 27/31 | 5/6 |
| service.clarify | 20/20 | 21/24 |
| service.evaluation | 299/323 | 165/209 |
| service.feedback | 39/39 | 19/22 |
| service.meal | 105/121 | 47/68 |
| service.recommend | 195/195 | 94/102 |
| service.risk | 22/22 | 16/16 |
| service.session | 73/89 | 18/30 |
| service.slot | 16/38 | 7/18 |
| service.trace | 27/31 | 12/18 |
| util | 8/13 | 3/6 |

Weakest spots: `service.slot` (16/38 lines), `service.meal` and `service.session` branches.

**Pitfall for the coverage gate:** the surefire `<argLine>` in `pom.xml` is a literal value, so it replaces the property that `jacoco:prepare-agent` sets, and no `jacoco.exec` would be written. This baseline attached the agent with `JAVA_TOOL_OPTIONS` instead (`includes=com.mealmind.*`, which limits instrumentation to project classes and removes nothing from the report). When JaCoCo is added to the build, the `argLine` must become `@{argLine} -Dnet.bytebuddy.experimental=true`.

## 4. ai-service

Command: `.venv\Scripts\python -m pytest -rs` in `ai-service/`. 251 passed, 14 skipped, about 12 s.

- All 14 skips are in `tests/test_backend_parity.py`, reason "no backend at http://localhost:8080". **The parity between `FakeBackend` and the real Java backend is not verified by this baseline.**

Coverage came from a second run with `--cov=app --cov=scripts --cov-branch` (same 251 / 14 result). No exclusions: there is no `.coveragerc` and no `pragma: no cover`.

| File | Statements missed | Line + branch cover |
|---|---|---|
| `app/main.py` | 15 of 93 | 82% |
| `app/llm.py` | 2 of 14 | 88% |
| `app/fake_backend.py` | 6 of 96 | 91% |
| `app/spend.py` | 1 of 21 | 92% |
| `app/recommend.py` | 5 of 103 | 94% |
| `app/backend.py` | 2 of 34 | 95% |
| `app/agent.py` | 5 of 175 | 96% |

The other files in `app/` are at 97% or higher. The five demo and experiment scripts in `scripts/` are at 0%. The offline harness in `evaluation/` is partly exercised by `tests/test_evaluation.py` but was **not measured**.

## 5. Frontend

Run in `frontend/`.

| Step | Command | Result |
|---|---|---|
| Type check | `npx tsc -b --force` | pass |
| Lint | `npm run lint` (oxlint) | pass: 0 errors, 6 warnings |
| Build | `npm run build` | pass: 62 modules; JS 235.31 kB (71.87 kB gzip), CSS 12.06 kB |

- `--force` is used because `tsc -b` is incremental and may skip the check when its build info says nothing changed.
- Lint warnings: 4 `react(set-state-in-effect)`, 2 `react(only-export-components)`.
- There are no test files, so there is no coverage number.
- `dist/` is ignored by git; no file under it is tracked.

## 6. How to reproduce (PowerShell)

These are the PowerShell forms of the commands; the baseline itself ran them from Git Bash. Run each block from the project root.

Backend. JaCoCo appends to an existing `target\jacoco.exec`, so remove an old one first for a clean number.

```powershell
cd backend
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-25'
mvn -B -ntp test
mvn -B -ntp dependency:get "-Dartifact=org.jacoco:org.jacoco.agent:0.8.14:jar:runtime"
$agent = "$env:USERPROFILE\.m2\repository\org\jacoco\org.jacoco.agent\0.8.14\org.jacoco.agent-0.8.14-runtime.jar".Replace('\','/')
$exec = "$((Get-Location).Path)\target\jacoco.exec".Replace('\','/')
$env:JAVA_TOOL_OPTIONS = "-javaagent:$agent=destfile=$exec,includes=com.mealmind.*"
mvn -B -ntp test "org.jacoco:jacoco-maven-plugin:0.8.14:report"
Remove-Item Env:JAVA_TOOL_OPTIONS
```

The report is `backend\target\site\jacoco\index.html`.

ai-service:

```powershell
cd ai-service
.venv\Scripts\python -m pip install pytest-cov
.venv\Scripts\python -m pytest -rs
$env:COVERAGE_FILE = "$env:TEMP\mealmind.coverage"
.venv\Scripts\python -m pytest --cov=app --cov=scripts --cov-branch --cov-report=term-missing
```

Frontend:

```powershell
cd frontend
npx tsc -b --force
npm run lint
npm run build
```

## 7. Open items

- `JAVA_HOME` points to JDK 17 on this machine. Decide whether to set it back to 25 or install JDK 21 to match the Dockerfile and a future CI.
- Not verified: the 2 symlink tests, the 14 backend parity tests.
- CI will need a MySQL service for the three integration test classes.
