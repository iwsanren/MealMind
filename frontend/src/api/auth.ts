import { apiFetch } from '../lib/apiClient'
import type { Credentials, CurrentUser } from '../types/auth'

interface TokenResponse {
  accessToken: string
  tokenType: string
  /** Seconds */
  expiresIn: number
}

export function register(credentials: Credentials): Promise<CurrentUser> {
  return apiFetch<CurrentUser>('/api/v1/auth/register', {
    method: 'POST',
    body: JSON.stringify(credentials),
    anonymous: true,
  })
}

export function login(credentials: Credentials): Promise<TokenResponse> {
  return apiFetch<TokenResponse>('/api/v1/auth/login', {
    method: 'POST',
    body: JSON.stringify(credentials),
    anonymous: true,
  })
}

/** Takes the token explicitly: it is asked before the token becomes the current session. */
export function getCurrentUser(token: string): Promise<CurrentUser> {
  return apiFetch<CurrentUser>('/api/v1/auth/me', {
    headers: { Authorization: `Bearer ${token}` },
    anonymous: true,
  })
}
