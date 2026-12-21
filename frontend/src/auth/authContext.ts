import { createContext, useContext } from 'react'
import type { Credentials, CurrentUser } from '../types/auth'

/**
 * restoring: a token from before the reload is being checked. unavailable: that check failed for a reason that says
 * nothing about the token (backend down), so the token is kept and can be checked again.
 */
export type AuthState =
  | { status: 'restoring' | 'signedOut' | 'unavailable'; user: null }
  | { status: 'signedIn'; user: CurrentUser }

export type AuthContextValue = AuthState & {
  signIn: (credentials: Credentials) => Promise<void>
  /** Creates the account and signs in. */
  signUp: (credentials: Credentials) => Promise<void>
  signOut: () => void
  /** Checks the stored token again, after `unavailable`. */
  retry: () => void
}

export const AuthContext = createContext<AuthContextValue | null>(null)

export function useAuth(): AuthContextValue {
  const value = useContext(AuthContext)
  if (!value) throw new Error('useAuth must be used inside <AuthProvider>')
  return value
}
