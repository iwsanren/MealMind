import { createSession } from '../api/session'
import { SIGNED_OUT_EVENT } from './apiClient'

const SESSION_ID_KEY = 'mealmind.sessionId'

let inFlight: Promise<string> | null = null

export async function getOrCreateSessionId(): Promise<string> {
  const cached = sessionStorage.getItem(SESSION_ID_KEY)
  if (cached) return cached

  if (!inFlight) {
    inFlight = createSession()
      .then(({ sessionId }) => {
        sessionStorage.setItem(SESSION_ID_KEY, sessionId)
        return sessionId
      })
      .finally(() => {
        inFlight = null
      })
  }

  return inFlight
}

// The chat session belongs to the user. It is kept where the token is kept, so two tabs can hold two logins.
window.addEventListener(SIGNED_OUT_EVENT, () => {
  sessionStorage.removeItem(SESSION_ID_KEY)
  inFlight = null
})
