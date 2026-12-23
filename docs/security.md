# Security

How login works in MealMind, how the services trust each other, how the secrets are handled, and what is **not** protected. It describes what the code does today, not what is planned, except where it says so.

## 1. What is protected today

| Part | State |
|---|---|
| `/api/v1/**` | Done. Needs a valid token, except for the public endpoints listed in section 3 |
| Web pages | Chat, personal meals and traces ask for a login. This guides the user; it is **not** protection, because anyone can call the API without our pages |
| `/internal/**` (called by ai-service) | Done. Needs the internal service token (section 4) |
| ai-service | Done. Needs its own service token, except `/health` (section 4) |
| Recommendations | Done. The speed and the money per day are limited, per user and for everybody together (section 5) |

## 2. The login flow

```
Browser                                Backend (Spring Security)                         MySQL
   │ POST /api/v1/auth/register           │                                                │
   │ {email, password} ──────────────────▶│ trim and lower-case the email, check the rules │
   │                                      │ BCrypt(password) ─────────────────────────────▶│ INSERT app_user
   │◀──────────── 201 {id, email} ────────│      (unique key on email: 409 if taken)       │
   │                                      │                                                │
   │ POST /api/v1/auth/login ────────────▶│ load by email, BCrypt compare ◀───────────────▶│ SELECT app_user
   │◀── 200 {accessToken, expiresIn} ─────│ sign a JWT                                     │
   │                                      │                                                │
   │ GET /api/v1/auth/me                  │                                                │
   │ Authorization: Bearer <token> ──────▶│ filter: signature, algorithm, issuer, expiry,  │
   │                                      │         subject is a user id                   │
   │                                      │ @CurrentUserId Long userId = sub ─────────────▶│ SELECT app_user
   │◀──────────── 200 {id, email} ────────│                                                │
```

| Answer | When | Body |
|---|---|---|
| 400 | The email or password breaks a rule, or the body is not valid JSON | `{"message": "..."}` |
| 401 | Wrong login data; or a missing, expired, changed or otherwise invalid token | `{"message": "..."}` |
| 409 | The email is already registered | `{"message": "..."}` |

Where it lives in the code (`backend/src/main/java/com/mealmind/`):

| File | Job |
|---|---|
| `security/SecurityConfig` | Which paths need a login; the 401 answer; BCrypt |
| `security/JwtConfig` | Reads the secret, signs and checks tokens, refuses to start without a proper secret |
| `security/AccessTokenService` | Decides what goes into a token and how long it lives |
| `security/CurrentUserIdArgumentResolver` | The only place that turns a token into a user id for controllers |
| `service/auth/AuthService` | Email and password rules, registration, login |

### Error answers

Every error of a controller has the body `{"message": "..."}` (`exception/GlobalExceptionHandler`).

| Status | When | Text |
|---|---|---|
| 400 | A rule is broken, a parameter is missing or has the wrong type, the body is missing or not valid JSON | Says what is wrong. For an unreadable body it is a fixed text, because the parser's own text can quote the body |
| 404, 409, 429 | See the sections below | Written for the user |
| 405, 415 | Wrong method (with an `Allow` header) or wrong content type | The name of the status |
| 500 | Anything unexpected | Always `Internal server error` |

The details of a 500, such as the failing SQL, are only in the backend log ("Unexpected error" with the stack trace). MyBatis prints `?` for the values of a statement, but MySQL's own text can quote a value, for example a duplicate key, so treat the log as confidential. The login check comes first: without a token, a wrong method or an unknown URL is a 401.

### Accounts and passwords

- The email is trimmed and lower-cased, so `Ann@Example.com` and `ann@example.com` are one account.
- A password has at least 10 characters and at most 72 bytes. The upper limit is BCrypt's: it ignores everything after byte 72, so a longer password would give a false sense of strength.
- Only a BCrypt hash is stored (cost 10, random salt inside the hash). The password itself is never stored or logged.
- A wrong password, an unknown email and an account that cannot log in give the same 401 and take the same amount of BCrypt work, so neither the text nor the response time tells whether an email is registered.

### Why CSRF protection is off

A CSRF attack works because the browser attaches cookies to a request by itself. This API uses no cookies: the token is in an `Authorization` header that only our own script adds. If the token ever moves into a cookie, CSRF protection has to be switched on.

### Accounts from before the login existed

Before migration V5 a user was only a number in a header. V5 creates one account without a password (`legacy-user-<id>@mealmind.invalid`) for every number that already owns data, and always for id 1, which owns the seeded personal meal. Nobody can log in to them. They reserve the ids: without them, the first person to register would be given id 1 and inherit that data.

Migration V6 then links meals, sessions and feedback to `app_user` with foreign keys, so data can only belong to an account that exists. It first creates placeholder accounts for numbers that appeared since V5, because a foreign key cannot be added while a single row has no matching account. The trace table has no foreign key on purpose: it is an audit log, and keeping it must not depend on the account.

To move data of an old number to a real account, change the owner in the database (`meal_item.owner_user_id`, and `user_id` in the other tables).

## 3. Who can reach what

The user id comes from **one place only**: the verified token, through `@CurrentUserId`. There is no header, path or body field that can name another user, and no default user.

**Public** (`SecurityConfig`): `POST /auth/register`, `POST /auth/login`, `GET /meals/public`, `GET /slot-options`, `GET /evaluations` and below (all under `/api/v1`). **Everything else under `/api/v1` needs a login**, also a new endpoint that nobody listed. `ApiAccessIntegrationTest` walks over all endpoints the application really has and fails when one is open without being on its list.

**Somebody else's data looks like missing data.** The ownership check is part of the SQL (`WHERE id = ? AND user_id = ?`), so the code cannot tell the two cases apart either:

| Request for another user's ... | Answer |
|---|---|
| personal meal (change, delete), session (recommend), trace (read, label, judge) | 404, with the same body as for an id that does not exist |
| list of traces of a session | 200 with an empty list |

404 and not 403, because 403 would confirm that the id exists.

**Towards ai-service** the backend sends the user id of the session it has just loaded for the logged-in user. The recommendation request itself has no field for a user id; one that is added to the body is ignored.

Feedback is always stored under the user of the token. It does not check that the session and the meal in it belong to that user: the row can only influence that user's own recommendations, and meals they may not see are filtered out when feedback is read.

## 4. Between the backend and ai-service

The two services call each other over HTTP. Each direction has its own secret, a **service token** in `Authorization: Bearer ...`:

```
Browser ──login token──▶ Backend ──MEALMIND_AI_SERVICE_TOKEN──▶ ai-service ──API key──▶ OpenAI
                         /internal/** ◀──MEALMIND_INTERNAL_TOKEN── (tools: search, feedback, risk check; trace)
```

| Step | Sent | Who checks what |
|---|---|---|
| Browser → backend | The user's login token | Backend: signature and expiry, the rate limit of this user, and that the session belongs to them |
| Backend → ai-service | `MEALMIND_AI_SERVICE_TOKEN`, and the user id as data | ai-service: the token first, then its global rate limit, then the body |
| ai-service → backend `/internal/**` | `MEALMIND_INTERNAL_TOKEN` | Backend: the token only. The user id in the request is believed |
| Answer on the way back | - | Backend: loads the meal again and checks owner, budget and allergens itself |

**What the trust means.** ai-service has no idea of users: it believes the user id the backend sends. In the same way the internal API believes ai-service. Whoever holds `MEALMIND_INTERNAL_TOKEN` can therefore read the personal meals and the feedback of **every** user and write traces. It deserves the same care as the database password. The user's login token never leaves the backend, and the model never sees a token or chooses a user id: ai-service sets it, not the LLM.

**Rules both sides follow**

- The token is compared in constant time (`MessageDigest.isEqual`, `hmac.compare_digest`), so the answer time does not help guessing.
- A missing, short (under 32 bytes) or reused value **stops the start**. The error names the variable, never the value. The backend asks for `MEALMIND_AI_SERVICE_TOKEN` only when the agent is enabled; the internal API is always there, so `MEALMIND_INTERNAL_TOKEN` is always required.
- Two different tokens, so one that leaks opens only one direction. A login token does not open `/internal/**`, and a service token is not a login.
- A refused call is logged without the token. Only `/health` of ai-service is open (the container health check needs it), and the generated API description under `/docs`, which shows nothing that is not in the source code.
- `/ping` is protected too: it calls the model, so it costs money.
- ai-service sends its token only to `/internal/**`. For the public slot options the backend would take it for a login token and answer 401.

| File | Job |
|---|---|
| `backend/.../security/SecurityConfig` | A filter chain of its own for `/internal/**`, before the one for users |
| `backend/.../security/InternalTokenFilter`, `ServiceTokens` | Recognises ai-service; checks the tokens at startup |
| `backend/.../service/recommend/AgentClient` | Adds the token to the call to ai-service |
| `ai-service/app/auth.py` | The startup check and the FastAPI dependency |
| `ai-service/app/main.py` | The router `paid`: everything on it needs the token and counts for the limit |
| `ai-service/app/backend.py` | Adds the token to calls to `/internal/**` |

**The network is a second barrier, not the only one.** Docker Compose publishes the backend and ai-service on `127.0.0.1` only. Started without Docker, the backend listens on every network interface of the machine (the default of Spring Boot), so there the token is the only barrier. In production (`docker-compose.prod.yml`) neither service has an open port, and Caddy answers 404 to `/internal/**`; see [`deployment.md`](deployment.md).

## 5. Rate limits and spending caps

| | Per user | For everybody together |
|---|---|---|
| Where | Backend, `RecommendRateLimiter` | ai-service, `app/rate_limit.py` |
| What counts | `POST /api/v1/sessions/{id}/recommend`, also with `mode=rules`, and `.../recommend/resume` | `/v1/recommend`, `/resume` and `/ping`, only with a valid token |
| Default | 10 per minute, 5 at once | 20 per minute, 10 at once |
| Over the limit | The user gets **429** with `Retry-After`; the chat shows how long to wait | ai-service answers 429; the backend answers with its rules and `fallbackReason: AGENT_RATE_LIMITED` |
| Change it with | `MEALMIND_RECOMMEND_RATE_PER_MINUTE`, `MEALMIND_RECOMMEND_RATE_BURST` | `AGENT_RATE_PER_MINUTE`, `AGENT_RATE_BURST` |

Two limits, because they answer two questions: is this one person asking too often, and is the service as a whole spending too fast? The first is that person's problem, so they are told. The second is not, so they still get an answer.

Both are **token buckets**: a full bucket allows a few requests at once, then it refills at a steady rate. A plain counter per minute would allow twice the limit around the change of the minute.

### Logins and new accounts

| | Login | New account |
|---|---|---|
| Where | Backend, `AuthRateLimiter`, before the password is checked | The same |
| Default per client address | 10 at once, then 60 per hour | 5 at once, then 5 per hour |
| Over the limit | **429** with `Retry-After`; the login page shows how long to wait | The same |
| Change it with | `MEALMIND_LOGIN_RATE_PER_HOUR`, `MEALMIND_LOGIN_RATE_BURST` | `MEALMIND_REGISTER_RATE_PER_HOUR`, `MEALMIND_REGISTER_RATE_BURST` |

- **By address, not by email.** A limit per email would let anybody lock somebody else out by typing wrong passwords. The price: people behind one address, such as an office, share a limit, and somebody with many addresses (IPv6 makes that easy) gets more attempts.
- **Every attempt counts**, also a successful one, so the limit does not reveal whether a password was right.
- **The address comes from the proxy** in production: `SERVER_FORWARD_HEADERS_STRATEGY=native`, and Caddy replaces whatever `X-Forwarded-For` a client sends. Without a proxy leave that setting out, otherwise anybody could invent an address.

**Limits of this solution**

- **The counters are in memory.** They start full after a restart, and every process counts for itself: with N instances the real limit is N times as high. This project runs one instance of each service. With more, the counters belong into a shared store such as Redis.
- **They limit the speed, not the bill.** At the full rate of 20 per minute and about $0.0034 per agent run, one day would cost about $97. The daily caps below limit the bill.
- **Accounts are free**, so somebody with many accounts gets around the limit per user, but not around the global one. The same is true for the daily caps.

### Daily spending caps

| | One user | Everybody together |
|---|---|---|
| Default per day | $0.10, about 29 agent runs | $0.50, about 147 agent runs |
| Change it with | `AGENT_USER_DAILY_CAP_USD` | `AGENT_DAILY_CAP_USD` |
| Over the cap | Status `USER_DAILY_LIMIT` | Status `DAILY_LIMIT` |

The chat then answers with the rules (`fallbackReason: AGENT_USER_DAILY_LIMIT` or `AGENT_DAILY_LIMIT`) and says that the agent is back at 00:00 UTC. A cap of 0 means no model call at all.

**How it works.** `app/spend.py` keeps a ledger, a small SQLite file with one row per day and user. Before every model call `start_call` compares the sums of the day with both caps; after the call the real cost, from the token counts of the answer, is added. Both agent loops get this through the tracker they already used for the cap of one request. The file is in the volume of the paused runs, so a restart does not reset it.

| Decision | Reason |
|---|---|
| In ai-service, not in the backend | The money is spent there. The backend learns the cost only when a run ends, and not at all when it gives up waiting |
| Checked before every call, not once per run | A run in progress stops as soon as the cap is reached |
| Not summed up from the traces | A trace is stored on a best-effort basis, and a run that was cut off may have none |
| The ledger cannot be read or written: no model call | Unknown is not "nothing spent". The rules answer, with `AGENT_ERROR` |
| A call cut off by the deadline is booked with $0.001 | It was probably paid, but its token counts never arrived. A normal call costs about $0.0006 |
| A model without a known price stops the start | Its cost could not be limited |

What was spent today:

```powershell
docker exec mealmind-ai-service-1 python -m app.spend
```

**Limits of the caps**

- **One ai-service process.** Calls that start at the same moment are allowed before either is booked, so a cap can be passed by about one call per run in progress. Several instances need one shared ledger, for example in MySQL.
- **Only calls through the service count.** The evaluation scripts have their own cap per run, and other programs with the same key are not seen. Set a budget at OpenAI too.
- `/ping` counts for everybody together with a fixed $0.001, more than it costs.

## 6. The login in the browser

| File (`frontend/src/`) | Job |
|---|---|
| `lib/apiClient.ts` | Stores the token, adds it to requests, ends the session when the backend refuses it |
| `auth/AuthProvider.tsx`, `auth/authContext.ts` | Who is signed in; `useAuth()` for components |
| `auth/RequireAuth.tsx` | The route guard around chat, personal meals and traces |
| `auth/nextPath.ts` | Where to go after the login |
| `pages/Login/` | Login and registration on one page |

- **After a reload** the stored token is checked with `/me` before a protected page is shown. If the backend cannot be reached, the token is kept and the page offers to try again; only a 401 removes it.
- **A 401 ends the session** (token removed, protected pages lead to the login), but only when the refused token is still the current one. A late answer to an old request therefore cannot end a newer login.
- **Public endpoints are called without the token.** Otherwise an expired token would make even the public meal library fail.
- **Coming back after the login:** the page is remembered in `/login?next=...`. Anyone can write such a link, so only a path on this site is accepted; `https://...`, `//other-site`, `/\other-site` and similar spellings lead to the home page (no open redirect).

### Where the token is stored

| Option | Can an injected script (XSS) read it? | After a reload | Other cost |
|---|---|---|---|
| `localStorage` | Yes, and it stays until it is deleted, even after the browser was closed | Still signed in | - |
| **`sessionStorage` (used)** | Yes, while the tab is open | Still signed in | Each tab has its own login |
| JavaScript memory | Harder, but a script can still send requests as the user | Signed out | Only pleasant with a refresh token |
| `httpOnly` cookie | No, but a script can still send requests as the user | Still signed in | The backend must set and clear the cookie and needs CSRF protection |

`sessionStorage` keeps the design simple and limits the damage: the token lives for at most 60 minutes and disappears with the tab. The real defence against XSS is not to have any: React escapes everything it renders, and the code does not use `dangerouslySetInnerHTML`. For a public product with sensitive data, the `httpOnly` cookie would be the better choice.

## 7. What is in a login token

A JWT signed with HS256. It is **signed, not encrypted**: anyone who holds it can read it, so it contains nothing secret and no email.

| Claim | Meaning |
|---|---|
| `iss` | Always `mealmind`; any other issuer is rejected |
| `sub` | The user id |
| `iat`, `exp` | Issued at, and expiry 60 minutes later |

The backend accepts only HS256. It does not follow the algorithm named in the token, so an unsigned token (`"alg": "none"`) is rejected. Clocks may differ by 60 seconds, so a token can be accepted up to a minute after it expired.

## 8. Secrets

| Variable | Used by | Purpose |
|---|---|---|
| `MEALMIND_JWT_SECRET` | backend | Signs and checks the login tokens |
| `MEALMIND_INTERNAL_TOKEN` | both | ai-service sends it, the backend checks it on `/internal/**` |
| `MEALMIND_AI_SERVICE_TOKEN` | both | The backend sends it, ai-service checks it |
| `OPENAI_API_KEY` | ai-service | Pays for the model calls. The backend never needs it |

The first three have at least 32 bytes and are three different values. Generate each one with:

```bash
python -c "import secrets; print(secrets.token_urlsafe(48))"
```

There are deliberately **no default values**. A default in the source code would be public, and whoever knows the JWT secret can create a valid token for any user. Without the variables the services do not start, and the error names the variable but never shows a value.

| Where | How it is set |
|---|---|
| Your machine | In `backend/.env` (git-ignored). `backend/.env.example` lists the names |
| Docker Compose | Taken from `--env-file backend/.env`; Compose stops with an error if it is missing |
| Tests and CI | Obvious fakes in `backend/src/test/resources/config/application.yml` and `ai-service/tests/conftest.py`; CI needs no secret |

### Changing a secret (rotation)

| Secret | What to do | What happens meanwhile |
|---|---|---|
| `MEALMIND_JWT_SECRET` | New value, restart the backend | Every login token issued before is invalid: everybody has to log in again. Also the emergency switch if the secret or a login token leaks |
| `MEALMIND_INTERNAL_TOKEN` or `MEALMIND_AI_SERVICE_TOKEN` | New value for **both** services, restart both, in any order | Until both run with the new value the agent does not work and the chat answers with its rules. Users stay logged in |

Each service accepts exactly one value, so a rotation without that short gap is not possible. It would need two valid values for a while (old and new), which is not worth it for one instance and a working fallback.

**What must never be in a log:** passwords, hashes, tokens and secrets. The request and response objects that carry them hide their content in `toString()`, three loggers are pinned to `INFO`, and tests check the captured log with detailed logging switched on (`AuthApiIntegrationTest`, `GlobalExceptionHandlerTest`, `InternalAccessIntegrationTest`, `AgentClientTest`, `ai-service/tests/test_auth.py`).

The pinned loggers are the user mapper (at `DEBUG` MyBatis prints statement parameters, including the hash) and two of Spring MVC that quote the JSON parser's error, which can contain a piece of the request body.

## 9. Known limitations

- **A token cannot be withdrawn on its own.** Until it expires (60 minutes) it stays valid, also after a logout. There is no refresh token and no block list; only `/me` checks that the account still exists.
- **A script injected into the page could read the token** (see the table in section 6).
- **Registration tells whether an email is taken** (409). Hiding that needs email confirmation, which this project does not have. Login does not reveal it.
- **Login attempts are limited per address only** (section 5), so somebody with many addresses can still guess slowly.
- **The service tokens do not expire** and identify a service, not a request. Whoever reads the traffic between the services could reuse them, so between two machines it needs HTTPS. Signed short-lived tokens or mutual TLS would be the next step.
- **The internal token opens the data of all users** (section 4). A narrower design would hand ai-service a short-lived token for one user per run.
- **The rate limits are in memory, and the daily spending caps assume one ai-service process** (section 5).
- **Emails are not verified**, and there is no password reset.
- **HTTPS is assumed.** The production setup has it ([`deployment.md`](deployment.md)). The development setup uses plain HTTP on one machine; anywhere else a token could be read on the way.

## 10. When something goes wrong

| What you see | Likely cause |
|---|---|
| The backend stops at startup: "MEALMIND_JWT_SECRET is missing or too short" | Add it to `backend/.env`, or start Compose with `--env-file backend/.env` |
| A service stops at startup: "MEALMIND_INTERNAL_TOKEN" or "MEALMIND_AI_SERVICE_TOKEN is missing or too short" | Same as above, for the service tokens. ai-service needs both, the backend the second one only with the agent enabled |
| "must be (two) different values" at startup | The same value was used twice. Generate one for each variable |
| The chat says "the AI agent was unavailable (AGENT_HTTP_401)" | ai-service refused the backend: `MEALMIND_AI_SERVICE_TOKEN` differs between the two. Restart both after changing it |
| "AGENT_UNVERIFIED" (or another agent reason) every time, and "Refused a call to the internal API" in the backend log | The other direction: `MEALMIND_INTERNAL_TOKEN` differs. Fix it soon: the model is still called, but its searches fail, so each attempt costs money for nothing, and no trace is stored |
| "AGENT_RATE_LIMITED" | The global limit of ai-service was reached. Wait, or raise `AGENT_RATE_PER_MINUTE` |
| "used up your AI budget for today" or "AI budget of this site is used up" in the chat | A daily cap. `python -m app.spend` in ai-service shows the numbers; raise the cap or wait for 00:00 UTC |
| "AGENT_ERROR" every time, and "spend ledger not usable" in the ai-service log | The file `AGENT_SPEND_DB` cannot be written: disk full, folder read-only or file damaged. Nothing is spent until it works again |
| 429 in the chat | This user asked too often. `Retry-After` says how many seconds to wait |
| 429 for everybody at the login | Behind a proxy without `SERVER_FORWARD_HEADERS_STRATEGY=native` all visitors share the proxy's address |
| 401 on a token that worked before | It is older than 60 minutes, or the secret changed since it was issued |
| 401 on `/api/v1/meals/public`, which is public | The request carries an invalid token. A bad token is refused everywhere; without a token the endpoint works |
| 401 on an endpoint that should be public | It is not on the public list in `SecurityConfig`; everything else is closed |
| 404 although the id exists in the database | It belongs to another user. Compare `user_id` or `owner_user_id` with the `id` that `/me` returns |
| 500 "Internal server error" | The reason is in the backend log: look for "Unexpected error" at that time |
| 500 when saving, and "foreign key constraint" in the backend log | The token belongs to an account that is no longer in the database, for example after the database was reset. Log out and in again |
| 401 at login although the password is right | The email differs, or it is a legacy account without a password |
| The page jumps to the login by itself | A request got a 401. Look for it in the browser's network tab; usually the token is older than 60 minutes |
| Signed out in a new tab | Expected: `sessionStorage` belongs to one tab |
| To see why a token was refused | Set `logging.level.org.springframework.security=TRACE` locally |
