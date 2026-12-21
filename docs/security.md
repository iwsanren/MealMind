# Security

How login works in MealMind, what a token contains, how the secrets are handled, and what is **not** protected yet. This document grows with the upgrade: it describes what the code does today, not what is planned, except where it says so.

## 1. What is protected today

| Part | State |
|---|---|
| Registration, login, `GET /api/v1/auth/me` | Done. `/me` needs a valid token |
| Web pages | Chat, personal meals and traces ask for a login. This guides the user; it is **not** protection, because anyone can call the API without our pages |
| The other `/api/v1/**` endpoints | **Not protected yet.** They still trust the plain `X-User-Id` header (default `1`). The web app already sends the token too, and fills the header with the id that `/me` returned |
| `/internal/**` (called by ai-service) | **Not protected yet** |
| ai-service | **Not protected yet.** Published on `127.0.0.1` only |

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

### Accounts and passwords

- The email is trimmed and lower-cased, so `Ann@Example.com` and `ann@example.com` are one account.
- A password has at least 10 characters and at most 72 bytes. The upper limit is BCrypt's: it ignores everything after byte 72, so a longer password would give a false sense of strength.
- Only a BCrypt hash is stored (cost 10, random salt inside the hash). The password itself is never stored or logged.
- A wrong password, an unknown email and an account that cannot log in give the same 401 and take the same amount of BCrypt work, so neither the text nor the response time tells whether an email is registered.

### Why CSRF protection is off

A CSRF attack works because the browser attaches cookies to a request by itself. This API uses no cookies: the token is in an `Authorization` header that only our own script adds. If the token ever moves into a cookie, CSRF protection has to be switched on.

### Accounts from before the login existed

Before migration V5 a user was only a number in a header. V5 creates one account without a password (`legacy-user-<id>@mealmind.invalid`) for every number that already owns data, and always for id 1, which owns the seeded personal meal. Nobody can log in to them. They reserve the ids: without them, the first person to register would be given id 1 and inherit that data.

There are no foreign keys from the data tables to `app_user` yet. As long as the header may name any number, a constraint would turn requests that work today into errors.

## 3. The login in the browser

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

## 4. What is in a token

A JWT signed with HS256. It is **signed, not encrypted**: anyone who holds it can read it, so it contains nothing secret and no email.

| Claim | Meaning |
|---|---|
| `iss` | Always `mealmind`; any other issuer is rejected |
| `sub` | The user id |
| `iat`, `exp` | Issued at, and expiry 60 minutes later |

The backend accepts only HS256. It does not follow the algorithm named in the token, so an unsigned token (`"alg": "none"`) is rejected. Clocks may differ by 60 seconds, so a token can be accepted up to a minute after it expired.

## 5. Secrets

| Variable | Used by | Purpose |
|---|---|---|
| `MEALMIND_JWT_SECRET` | backend | Signs and checks the login tokens. At least 32 bytes |

Generate a value with:

```bash
python -c "import secrets; print(secrets.token_urlsafe(48))"
```

There is deliberately **no default value**. A default in the source code would be public, and whoever knows the secret can create a valid token for any user. Without the variable the backend does not start, and the error names the variable but never shows a value.

| Where | How it is set |
|---|---|
| Your machine | In `backend/.env` (git-ignored). `backend/.env.example` lists the names |
| Docker Compose | Taken from `--env-file backend/.env`; Compose stops with an error if it is missing |
| Backend tests and CI | An obvious fake in `backend/src/test/resources/config/application.yml`; CI needs no secret |

**Changing the secret** makes every token issued before invalid: everybody has to log in again. That is also the emergency switch if the secret or a token leaks.

**What must never be in a log:** passwords, hashes, tokens and secrets. The request and response objects that carry them hide their content in `toString()`, the user mapper is pinned to `INFO` (at `DEBUG` MyBatis prints statement parameters, including the hash), and `AuthApiIntegrationTest` checks the captured log with detailed logging switched on.

## 6. Known limitations

- **A token cannot be withdrawn on its own.** Until it expires (60 minutes) it stays valid, also after a logout. There is no refresh token and no block list; only `/me` checks that the account still exists.
- **A script injected into the page could read the token** (see the table in section 3).
- **Registration tells whether an email is taken** (409). Hiding that needs email confirmation, which this project does not have. Login does not reveal it.
- **There is no limit on login or registration attempts**, so passwords can be guessed online, slowed down only by BCrypt.
- **Emails are not verified**, and there is no password reset.
- **HTTPS is assumed.** The development setup uses plain HTTP on one machine; anywhere else a token could be read on the way.

## 7. When something goes wrong

| What you see | Likely cause |
|---|---|
| The backend stops at startup: "MEALMIND_JWT_SECRET is missing or too short" | Add it to `backend/.env`, or start Compose with `--env-file backend/.env` |
| 401 on a token that worked before | It is older than 60 minutes, or the secret changed since it was issued |
| 401 on `/api/v1/meals/public`, which is public | The request carries an invalid token. A bad token is refused everywhere; without a token the endpoint works |
| 401 at login although the password is right | The email differs, or it is a legacy account without a password |
| The page jumps to the login by itself | A request got a 401. Look for it in the browser's network tab; usually the token is older than 60 minutes |
| Signed out in a new tab | Expected: `sessionStorage` belongs to one tab |
| To see why a token was refused | Set `logging.level.org.springframework.security=TRACE` locally |
