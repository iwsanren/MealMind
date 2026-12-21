import { useState, type FormEvent } from 'react'
import { Navigate, useSearchParams } from 'react-router-dom'
import { useAuth } from '../../auth/authContext'
import { safeNextPath } from '../../auth/nextPath'
import { Button } from '../../components/Button'
import { ApiError } from '../../lib/apiClient'

type Mode = 'login' | 'register'

/** Same rule as the backend (AuthService), checked here too so the user sees it before sending. */
const MIN_PASSWORD_CHARS = 10

const TEXT = {
  login: {
    title: 'Log in',
    submit: 'Log in',
    busy: 'Logging in...',
    question: 'No account yet?',
    other: 'Create one',
  },
  register: {
    title: 'Create an account',
    submit: 'Create account',
    busy: 'Creating account...',
    question: 'Already have an account?',
    other: 'Log in instead',
  },
}

const INPUT_CLASS =
  'rounded-sm border border-border bg-surface px-3 py-2 text-[14px] text-text-primary focus:border-accent focus:outline-none'

function explain(error: unknown): string {
  // The backend explains 4xx answers in words meant for the user; the text of a 5xx can be a technical detail.
  if (error instanceof ApiError && error.status < 500 && error.detail) return error.detail
  return 'Something went wrong. Please try again.'
}

export function LoginPage() {
  const auth = useAuth()
  const [searchParams] = useSearchParams()
  const [mode, setMode] = useState<Mode>('login')
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  // Also the way out after a successful login: the page needs no navigation code of its own.
  if (auth.status === 'signedIn') return <Navigate to={safeNextPath(searchParams.get('next'))} replace />

  const text = TEXT[mode]

  function switchMode() {
    setMode(mode === 'login' ? 'register' : 'login')
    setError(null)
  }

  function validate(): string | null {
    if (!email.trim() || !password) return 'Enter your email and password.'
    if (mode === 'register' && password.length < MIN_PASSWORD_CHARS) {
      return `Use at least ${MIN_PASSWORD_CHARS} characters for the password.`
    }
    return null
  }

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    const problem = validate()
    setError(problem)
    if (problem) return

    setSubmitting(true)
    try {
      await (mode === 'login' ? auth.signIn : auth.signUp)({ email: email.trim(), password })
    } catch (err) {
      setError(explain(err))
      setSubmitting(false)
    }
  }

  return (
    <div className="mx-auto flex max-w-sm flex-col gap-6 px-6 py-16">
      <header className="flex flex-col gap-1">
        <h1>{text.title}</h1>
        <p className="text-text-secondary">Chat, your own meals and traces belong to your account.</p>
      </header>

      {/* noValidate: one place and one style for error messages, not the browser's bubbles */}
      <form
        noValidate
        onSubmit={handleSubmit}
        className="flex flex-col gap-4 rounded border border-border bg-surface p-5"
      >
        <label className="flex flex-col gap-1 text-[13px] text-text-secondary">
          Email
          <input
            type="email"
            autoComplete="email"
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            className={INPUT_CLASS}
          />
        </label>
        <label className="flex flex-col gap-1 text-[13px] text-text-secondary">
          Password
          <input
            type="password"
            autoComplete={mode === 'login' ? 'current-password' : 'new-password'}
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            className={INPUT_CLASS}
          />
        </label>
        {mode === 'register' && (
          <p className="text-[12px] text-text-secondary">At least {MIN_PASSWORD_CHARS} characters.</p>
        )}

        {error && (
          <p role="alert" className="text-[13px] text-danger">
            {error}
          </p>
        )}

        <Button type="submit" disabled={submitting}>
          {submitting ? text.busy : text.submit}
        </Button>
      </form>

      <p className="flex items-center gap-2 text-[13px] text-text-secondary">
        {text.question}
        <button
          type="button"
          onClick={switchMode}
          disabled={submitting}
          className="font-medium text-accent hover:underline"
        >
          {text.other}
        </button>
      </p>
    </div>
  )
}

export default LoginPage
