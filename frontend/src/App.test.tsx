import { act, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import App from './App'
import { getToken, startSession } from './lib/apiClient'
import { SLOT_OPTIONS, TEST_USER } from './test/fixtures'
import { failWith, gate, mockApi } from './test/mockApi'

const TOKEN = 'fake-token'
const PASSWORD = 'fake-password-1'
const LOGIN_ANSWER = { accessToken: TOKEN, tokenType: 'Bearer', expiresIn: 3600 }

// App uses BrowserRouter, so each test moves the (jsdom) address bar before rendering.
function openAt(path: string, routes: Record<string, object> = {}) {
  window.history.pushState({}, '', path)
  const api = mockApi({
    'GET /api/v1/auth/me': TEST_USER,
    'POST /api/v1/auth/login': LOGIN_ANSWER,
    'GET /api/v1/slot-options': SLOT_OPTIONS,
    'GET /api/v1/meals/public': [],
    'GET /api/v1/meals/personal': [],
    'GET /api/v1/evaluations': [],
    ...routes,
  })
  render(<App />)
  return api
}

const storeToken = () => sessionStorage.setItem('mealmind.token', TOKEN)
const address = () => window.location.pathname + window.location.search
const press = (name: string) => userEvent.click(screen.getByRole('button', { name }))

async function fillIn(email: string, password: string) {
  const user = userEvent.setup()
  await user.type(await screen.findByLabelText('Email'), email)
  await user.type(screen.getByLabelText('Password'), password)
}

const PAGES: [string, string | RegExp][] = [
  ['/', 'Decide what to eat, without the back-and-forth.'],
  ['/chat', 'Ask for a meal recommendation.'],
  ['/meals/personal', 'Manage the meals you actually eat.'],
  ['/meals/public', 'Browse shared meals and filter by tag.'],
  ['/admin/traces', 'Inspect request traces and label expected answers.'],
  ['/admin/evaluations', /How a single model call, a verified call and the agent compare/],
]
const PUBLIC = ['/', '/meals/public', '/admin/evaluations']

describe('App routes', () => {
  it.each(PAGES)('shows the right page at %s', async (path, text) => {
    storeToken()
    openAt(path)

    expect(await screen.findByText(text)).toBeInTheDocument()
    expect(screen.getByRole('navigation')).toBeInTheDocument()
  })

  it.each(PAGES.filter(([path]) => PUBLIC.includes(path)))('shows %s without a login', async (path, text) => {
    const api = openAt(path)

    expect(await screen.findByText(text)).toBeInTheDocument()
    expect(address()).toBe(path)
    for (const call of api.calls) expect(call.headers).not.toHaveProperty('Authorization')
  })

  it.each(['/chat', '/meals/personal', '/admin/traces?limit=5'])('asks for a login before showing %s', async (path) => {
    const api = openAt(path)

    expect(await screen.findByRole('heading', { name: 'Log in' })).toBeInTheDocument()
    expect(address()).toBe(`/login?next=${encodeURIComponent(path)}`)
    expect(api.calls).toHaveLength(0)
  })
})

describe('logging in', () => {
  it('returns to the page the user wanted and uses the token from then on', async () => {
    const api = openAt('/meals/personal')
    await fillIn(' ann@example.com ', PASSWORD)
    await press('Log in')

    expect(await screen.findByText('Manage the meals you actually eat.')).toBeInTheDocument()
    expect(address()).toBe('/meals/personal')
    expect(screen.getByText(TEST_USER.email)).toBeInTheDocument()
    expect(api.callsTo('POST /api/v1/auth/login')[0].body).toEqual({ email: 'ann@example.com', password: PASSWORD })
    await waitFor(() => expect(api.callsTo('GET /api/v1/meals/personal')).toHaveLength(1))
    expect(api.callsTo('GET /api/v1/meals/personal')[0].headers).toMatchObject({
      Authorization: `Bearer ${TOKEN}`,
      'X-User-Id': String(TEST_USER.id),
    })
  })

  it('never leaves the site, whatever the link says', async () => {
    openAt('/login?next=//evil.example/chat')
    await fillIn('ann@example.com', PASSWORD)
    await press('Log in')

    expect(await screen.findByText('Decide what to eat, without the back-and-forth.')).toBeInTheDocument()
    expect(address()).toBe('/')
  })

  it('explains a wrong password, stores nothing and lets the user try again', async () => {
    let attempt = 0
    openAt('/login', {
      'POST /api/v1/auth/login': () =>
        ++attempt === 1 ? failWith(401, 'Email or password is incorrect') : LOGIN_ANSWER,
    })
    await fillIn('ann@example.com', 'a-wrong-password')
    await press('Log in')

    expect(await screen.findByRole('alert')).toHaveTextContent('Email or password is incorrect')
    expect(getToken()).toBeNull()

    await press('Log in')
    expect(await screen.findByRole('button', { name: 'Log out' })).toBeInTheDocument()
  })

  it('shows a neutral message, not the technical one, when the server fails', async () => {
    openAt('/login', { 'POST /api/v1/auth/login': failWith(500, 'SQL syntax error near ...') })
    await fillIn('ann@example.com', PASSWORD)
    await press('Log in')

    expect(await screen.findByRole('alert')).toHaveTextContent('Something went wrong. Please try again.')
  })

  it('stores no token when the account cannot be loaded afterwards', async () => {
    openAt('/login', { 'GET /api/v1/auth/me': failWith(503) })
    await fillIn('ann@example.com', PASSWORD)
    await press('Log in')

    expect(await screen.findByRole('alert')).toBeInTheDocument()
    expect(getToken()).toBeNull()
  })

  it('checks for empty fields before sending anything', async () => {
    const api = openAt('/login')
    await screen.findByLabelText('Email')
    await press('Log in')

    expect(screen.getByRole('alert')).toHaveTextContent('Enter your email and password.')
    expect(api.calls).toHaveLength(0)
  })

  it('cannot be sent twice while it is running', async () => {
    const answer = gate()
    openAt('/login', {
      'POST /api/v1/auth/login': async () => {
        await answer.opened
        return LOGIN_ANSWER
      },
    })
    await fillIn('ann@example.com', PASSWORD)
    await press('Log in')

    expect(screen.getByRole('button', { name: 'Logging in...' })).toBeDisabled()
    answer.open()
    expect(await screen.findByRole('button', { name: 'Log out' })).toBeInTheDocument()
  })

  it('forgets the chat session of whoever used this tab before', async () => {
    sessionStorage.setItem('mealmind.sessionId', 'sess_of_somebody_else')
    openAt('/login')
    await fillIn('ann@example.com', PASSWORD)
    await press('Log in')

    expect(await screen.findByRole('button', { name: 'Log out' })).toBeInTheDocument()
    expect(sessionStorage.getItem('mealmind.sessionId')).toBeNull()
  })
})

describe('registering', () => {
  it('creates the account on the same page and signs in', async () => {
    const api = openAt('/login?next=/chat', { 'POST /api/v1/auth/register': TEST_USER })
    await userEvent.click(await screen.findByRole('button', { name: 'Create one' }))
    await fillIn('ann@example.com', PASSWORD)
    await press('Create account')

    expect(await screen.findByText('Ask for a meal recommendation.')).toBeInTheDocument()
    expect(api.calls.map((c) => c.path)).toEqual(['/api/v1/auth/register', '/api/v1/auth/login', '/api/v1/auth/me'])
  })

  it('says that the email is taken, and switching to the login clears the message', async () => {
    openAt('/login', { 'POST /api/v1/auth/register': failWith(409, 'This email is already registered') })
    await userEvent.click(await screen.findByRole('button', { name: 'Create one' }))
    await fillIn('ann@example.com', PASSWORD)
    await press('Create account')

    expect(await screen.findByRole('alert')).toHaveTextContent('This email is already registered')
    await press('Log in instead')
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Log in' })).toBeInTheDocument()
  })

  it('refuses a short password before sending it', async () => {
    const api = openAt('/login')
    await userEvent.click(await screen.findByRole('button', { name: 'Create one' }))
    await fillIn('ann@example.com', 'ninechars')
    await press('Create account')

    expect(screen.getByRole('alert')).toHaveTextContent('Use at least 10 characters')
    expect(api.calls).toHaveLength(0)
  })
})

describe('after a reload', () => {
  it('checks the stored token first and then shows the page', async () => {
    storeToken()
    const answer = gate()
    const api = openAt('/chat', {
      'GET /api/v1/auth/me': async () => {
        await answer.opened
        return TEST_USER
      },
    })

    expect(screen.getByText('Checking your login...')).toBeInTheDocument()
    answer.open()
    expect(await screen.findByText('Ask for a meal recommendation.')).toBeInTheDocument()
    expect(address()).toBe('/chat')
    expect(api.callsTo('GET /api/v1/auth/me')[0].headers.Authorization).toBe(`Bearer ${TOKEN}`)
  })

  it('asks for a login when the stored token has expired, and removes it', async () => {
    storeToken()
    openAt('/chat', { 'GET /api/v1/auth/me': failWith(401) })

    expect(await screen.findByRole('heading', { name: 'Log in' })).toBeInTheDocument()
    expect(address()).toBe('/login?next=%2Fchat')
    expect(getToken()).toBeNull()
  })

  it('keeps the token when the server is down, and can check it again', async () => {
    storeToken()
    let attempt = 0
    openAt('/chat', { 'GET /api/v1/auth/me': () => (++attempt === 1 ? failWith(503) : TEST_USER) })

    expect(await screen.findByText(/could not be checked/)).toBeInTheDocument()
    expect(getToken()).toBe(TOKEN)
    await press('Try again')
    expect(await screen.findByText('Ask for a meal recommendation.')).toBeInTheDocument()
  })

  it.each([
    ['accepted', TEST_USER],
    ['failed', failWith(503)],
  ])('ignores an %s answer for an old token once a newer one is in use', async (_, late) => {
    storeToken()
    const answer = gate()
    openAt('/chat', {
      'GET /api/v1/auth/me': async () => {
        await answer.opened
        return late
      },
    })
    startSession('newer-token', 8)
    await act(async () => {
      answer.open()
      await new Promise((resolve) => setTimeout(resolve, 20))
    })

    expect(getToken()).toBe('newer-token')
    expect(screen.queryByText('Ask for a meal recommendation.')).not.toBeInTheDocument()
    expect(screen.queryByText(/could not be checked/)).not.toBeInTheDocument()
  })
})

describe('the end of a session', () => {
  it('logs out: the token is gone and protected pages ask for a login again', async () => {
    storeToken()
    openAt('/chat')
    await userEvent.click(await screen.findByRole('button', { name: 'Log out' }))

    expect(await screen.findByRole('heading', { name: 'Log in' })).toBeInTheDocument()
    expect(getToken()).toBeNull()
    expect(sessionStorage).toHaveLength(0)
  })

  it('a 401 from any request signs the user out and leads back to the same page after the login', async () => {
    storeToken()
    let expired = true
    openAt('/meals/personal', { 'GET /api/v1/meals/personal': () => (expired ? failWith(401) : []) })

    expect(await screen.findByRole('heading', { name: 'Log in' })).toBeInTheDocument()
    expect(getToken()).toBeNull()
    expect(address()).toBe('/login?next=%2Fmeals%2Fpersonal')

    expired = false
    await fillIn('ann@example.com', PASSWORD)
    await press('Log in')
    expect(await screen.findByText('Manage the meals you actually eat.')).toBeInTheDocument()
  })

  it('a 401 on a public page only signs out, without sending the user away', async () => {
    storeToken()
    openAt('/', { 'GET /api/v1/meals/personal': failWith(401) })

    await waitFor(() => expect(getToken()).toBeNull())
    expect(await screen.findByText('Not signed in')).toBeInTheDocument()
    expect(address()).toBe('/')
  })
})
