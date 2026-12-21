const API_BASE_URL = ''
const TOKEN_KEY = 'mealmind.token'

/** Fired when the login ends: by logging out, or because the backend refused the current token. */
export const SIGNED_OUT_EVENT = 'mealmind:signed-out'

export class ApiError extends Error {
  status: number
  /** The backend's own explanation ({"message": ...}), when it sent one. */
  detail: string | null

  constructor(status: number, message: string, detail: string | null = null) {
    super(message)
    this.status = status
    this.detail = detail
  }
}

// Transitional: most endpoints still read X-User-Id instead of the token. Kept in memory only, always the id that
// /auth/me returned for the token, so nobody can type in somebody else's.
let userId: number | null = null

/**
 * sessionStorage: survives a reload, ends with the tab, and is not shared with other tabs. A script injected into
 * the page could still read it; docs/security.md compares the alternatives.
 */
export function getToken(): string | null {
  return sessionStorage.getItem(TOKEN_KEY)
}

export function startSession(token: string, id: number): void {
  sessionStorage.setItem(TOKEN_KEY, token)
  userId = id
}

export function endSession(): void {
  sessionStorage.removeItem(TOKEN_KEY)
  userId = null
  window.dispatchEvent(new Event(SIGNED_OUT_EVENT))
}

export interface ApiRequest extends RequestInit {
  /**
   * For endpoints that need no login: send no token. An expired token would make even a public endpoint answer 401,
   * and a wrong password at login must not count as "your session has ended".
   */
  anonymous?: boolean
}

export async function apiFetch<T>(path: string, { anonymous = false, ...init }: ApiRequest = {}): Promise<T> {
  const token = anonymous ? null : getToken()
  const res = await fetch(`${API_BASE_URL}${path}`, {
    ...init,
    headers: {
      'Content-Type': 'application/json',
      ...(token && { Authorization: `Bearer ${token}` }),
      ...(token && userId !== null && { 'X-User-Id': String(userId) }),
      ...init.headers,
    },
  })

  if (!res.ok) {
    // Only when the refused token is still the current one: a late answer to an old token must not end a new login.
    if (res.status === 401 && token && token === getToken()) endSession()
    throw new ApiError(res.status, `Request to ${path} failed with status ${res.status}`, await readMessage(res))
  }

  const text = await res.text()
  return (text ? JSON.parse(text) : undefined) as T
}

async function readMessage(res: Response): Promise<string | null> {
  try {
    const body: unknown = await res.json()
    const message = (body as { message?: unknown } | null)?.message
    return typeof message === 'string' ? message : null
  } catch {
    return null // empty body, or an error page that is not JSON
  }
}
