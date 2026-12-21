import { useState } from 'react'
import { Link, useLocation } from 'react-router-dom'
import { submitFeedback } from '../api/feedback'
import { useAuth } from '../auth/authContext'
import { loginPath } from '../auth/nextPath'
import { ApiError } from '../lib/apiClient'
import { getOrCreateSessionId } from '../lib/session'
import type { FeedbackRequest } from '../types/feedback'
import { Button } from './Button'
import { buttonClassName } from './buttonClassName'

interface FeedbackButtonsProps {
  mealId: number
  sessionId?: string
}

/** Feedback belongs to a user. The public library is open to everyone, so there visitors get a way in instead. */
export function FeedbackButtons(props: FeedbackButtonsProps) {
  const { user } = useAuth()
  return user ? <SignedInFeedbackButtons {...props} /> : <LoginToRate />
}

function LoginToRate() {
  const { pathname, search } = useLocation()
  return (
    <Link to={loginPath(pathname + search)} className={buttonClassName('ghost')}>
      Log in to rate
    </Link>
  )
}

function SignedInFeedbackButtons({ mealId, sessionId }: FeedbackButtonsProps) {
  const [feedbackGiven, setFeedbackGiven] = useState<FeedbackRequest['action'] | null>(null)
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function handleFeedback(action: FeedbackRequest['action']) {
    setSubmitting(true)
    setError(null)
    try {
      const resolvedSessionId = sessionId ?? (await getOrCreateSessionId())
      await submitFeedback({
        sessionId: resolvedSessionId,
        itemId: mealId,
        action,
        rating: action === 'LIKE' ? 5 : 2,
        reason: '',
      })
      setFeedbackGiven(action)
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Failed to submit feedback.')
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <div className="flex flex-col items-end gap-1">
      <div className="flex gap-2">
        <Button
          variant={feedbackGiven === 'LIKE' ? 'secondary' : 'ghost'}
          disabled={submitting}
          onClick={() => handleFeedback('LIKE')}
        >
          Like
        </Button>
        <Button
          variant={feedbackGiven === 'DISLIKE' ? 'secondary' : 'ghost'}
          disabled={submitting}
          onClick={() => handleFeedback('DISLIKE')}
        >
          Dislike
        </Button>
      </div>
      {error && <span className="text-[12px] text-danger">{error}</span>}
    </div>
  )
}
