import { useEffect, useMemo, useState, type ReactNode } from 'react'
import * as authApi from '../api/auth'
import { ApiError, endSession, getToken, SIGNED_OUT_EVENT, startSession } from '../lib/apiClient'
import type { Credentials } from '../types/auth'
import { AuthContext, type AuthState } from './authContext'

const SIGNED_OUT: AuthState = { status: 'signedOut', user: null }
const RESTORING: AuthState = { status: 'restoring', user: null }

async function signIn(credentials: Credentials) {
  const { accessToken } = await authApi.login(credentials)
  const user = await authApi.getCurrentUser(accessToken)
  // Drops whatever an earlier user left behind (e.g. the chat session id) before the new session starts.
  endSession()
  startSession(accessToken, user.id)
  return user
}

/** The one owner of "who is signed in". The token itself lives in apiClient, which attaches it to requests. */
export function AuthProvider({ children }: { children: ReactNode }) {
  const [state, setState] = useState<AuthState>(() => (getToken() ? RESTORING : SIGNED_OUT))

  useEffect(() => {
    const handleSignedOut = () => setState(SIGNED_OUT)
    window.addEventListener(SIGNED_OUT_EVENT, handleSignedOut)
    return () => window.removeEventListener(SIGNED_OUT_EVENT, handleSignedOut)
  }, [])

  useEffect(() => {
    const token = getToken()
    if (state.status !== 'restoring' || !token) return
    let cancelled = false
    // Also stale when somebody signed in while the old token was still being checked.
    const isStale = () => cancelled || token !== getToken()
    authApi.getCurrentUser(token).then(
      (user) => {
        if (isStale()) return
        startSession(token, user.id)
        setState({ status: 'signedIn', user })
      },
      (error: unknown) => {
        if (isStale()) return
        if (error instanceof ApiError && error.status === 401) endSession()
        else setState({ status: 'unavailable', user: null })
      },
    )
    return () => {
      cancelled = true
    }
  }, [state.status])

  const value = useMemo(
    () => ({
      ...state,
      signIn: async (credentials: Credentials) => {
        const user = await signIn(credentials)
        setState({ status: 'signedIn', user })
      },
      signUp: async (credentials: Credentials) => {
        await authApi.register(credentials)
        const user = await signIn(credentials)
        setState({ status: 'signedIn', user })
      },
      signOut: endSession,
      retry: () => setState(RESTORING),
    }),
    [state],
  )

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}
