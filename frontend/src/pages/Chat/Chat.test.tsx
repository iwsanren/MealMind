import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { SignedIn } from '../../test/auth'
import { meal } from '../../test/fixtures'
import { failWith, gate, mockApi } from '../../test/mockApi'
import ChatPage from './index'

const reply = (extra: Record<string, unknown> = {}) => ({
  sessionId: 'sess_1',
  source: 'RULES',
  fallbackReason: 'AGENT_DISABLED',
  text: 'Try a light soup',
  meals: [],
  traceId: null,
  ...extra,
})

const input = () => screen.getByPlaceholderText(/in the mood/)

async function send(text: string, user = userEvent.setup()) {
  await user.type(input(), text)
  await user.click(screen.getByRole('button', { name: 'Send' }))
}

function chatApi(answer: object = reply()) {
  return mockApi({
    'POST /api/v1/sessions': { sessionId: 'sess_1' },
    'POST /api/v1/sessions/sess_1/recommend': answer,
  })
}

describe('ChatPage', () => {
  it('starts with a greeting about the public library', () => {
    render(<ChatPage />, { wrapper: SignedIn })
    expect(screen.getByText(/suggest something from the public library/)).toBeInTheDocument()
  })

  it('creates a session, sends the message and shows the reply with its source', async () => {
    const api = chatApi()
    render(<ChatPage />, { wrapper: SignedIn })

    await send('something light')

    expect(await screen.findByText('Try a light soup')).toBeInTheDocument()
    expect(screen.getByText('something light')).toBeInTheDocument()
    expect(screen.getByText('Rule-based answer (AI agent is off)')).toBeInTheDocument()
    expect(api.calls.map((c) => `${c.method} ${c.path}`)).toEqual([
      'POST /api/v1/sessions?sourceMode=PUBLIC',
      'POST /api/v1/sessions/sess_1/recommend',
    ])
    expect(api.calls[1].body).toEqual({ message: 'something light' })
  })

  it('sends on Enter', async () => {
    const api = chatApi()
    render(<ChatPage />, { wrapper: SignedIn })

    await userEvent.type(input(), 'dinner{Enter}')

    expect(await screen.findByText('Try a light soup')).toBeInTheDocument()
    expect(api.callsTo('POST /api/v1/sessions/sess_1/recommend')).toHaveLength(1)
  })

  it('does not send a blank message', async () => {
    const api = chatApi()
    render(<ChatPage />, { wrapper: SignedIn })

    await send('   ')

    expect(api.calls).toHaveLength(0)
  })

  it('clears and disables the input while the answer is on its way', async () => {
    const answerGate = gate()
    mockApi({
      'POST /api/v1/sessions': { sessionId: 'sess_1' },
      'POST /api/v1/sessions/sess_1/recommend': async () => {
        await answerGate.opened
        return reply()
      },
    })
    render(<ChatPage />, { wrapper: SignedIn })

    await send('hello')

    expect(input()).toBeDisabled()
    expect(input()).toHaveValue('')
    expect(screen.getByText(/Thinking/)).toBeInTheDocument()
    answerGate.open()
    expect(await screen.findByText('Try a light soup')).toBeInTheDocument()
    expect(input()).toBeEnabled()
    expect(screen.queryByText(/Thinking/)).not.toBeInTheDocument()
  })

  it('reuses the session for the next message', async () => {
    const api = chatApi()
    render(<ChatPage />, { wrapper: SignedIn })
    const user = userEvent.setup()

    await send('first', user)
    await screen.findByText('Try a light soup')
    await send('second', user)
    await waitFor(() => expect(api.callsTo('POST /api/v1/sessions/sess_1/recommend')).toHaveLength(2))

    expect(api.callsTo('POST /api/v1/sessions')).toHaveLength(1)
  })

  it('shows the AI agent label with the trace id and the recommended meals', async () => {
    chatApi(reply({ source: 'AGENT', fallbackReason: null, traceId: 'tr_9', meals: [meal({ id: 3, name: 'Miso soup' })] }))
    render(<ChatPage />, { wrapper: SignedIn })

    await send('soup')

    expect(await screen.findByText('AI agent · trace tr_9')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Miso soup' })).toBeInTheDocument()
  })

  it('shows why a rule-based fallback was used', async () => {
    chatApi(reply({ fallbackReason: 'AGENT_TIMEOUT' }))
    render(<ChatPage />, { wrapper: SignedIn })

    await send('soup')

    expect(await screen.findByText(/the AI agent was unavailable \(AGENT_TIMEOUT\)/)).toBeInTheDocument()
  })

  it('shows the API error and re-enables the input', async () => {
    mockApi({ 'POST /api/v1/sessions': failWith(500) })
    render(<ChatPage />, { wrapper: SignedIn })

    await send('hello')

    expect(await screen.findByText(/failed with status 500/)).toBeInTheDocument()
    expect(input()).toBeEnabled()
  })

  it('says how long to wait when the limit is reached, and lets the user try again', async () => {
    chatApi(failWith(429, 'Too many requests. Please try again in 6 seconds.'))
    render(<ChatPage />, { wrapper: SignedIn })

    await send('something light')

    expect(await screen.findByText('Too many requests. Please try again in 6 seconds.')).toBeInTheDocument()
    expect(input()).toBeEnabled()
  })

  it('shows a generic message for an unexpected error', async () => {
    mockApi({
      'POST /api/v1/sessions': () => {
        throw new Error('network down')
      },
    })
    render(<ChatPage />, { wrapper: SignedIn })

    await send('hello')

    expect(await screen.findByText('Failed to send message.')).toBeInTheDocument()
  })

  it('fills the input from a quick reply without sending it', async () => {
    const api = chatApi()
    render(<ChatPage />, { wrapper: SignedIn })

    await userEvent.click(screen.getByRole('button', { name: 'Low-fat dinner idea' }))

    expect(input()).toHaveValue('Low-fat dinner idea')
    expect(api.calls).toHaveLength(0)
  })

  it('switching to personal resets the conversation and uses the PERSONAL mode', async () => {
    const api = chatApi()
    render(<ChatPage />, { wrapper: SignedIn })
    const user = userEvent.setup()
    await send('first', user)
    await screen.findByText('Try a light soup')

    await user.click(screen.getByRole('button', { name: 'Personal' }))

    expect(screen.queryByText('Try a light soup')).not.toBeInTheDocument()
    expect(screen.getByText(/from your personal meals/)).toBeInTheDocument()
    await send('again', user)
    await waitFor(() => expect(api.callsTo('POST /api/v1/sessions')).toHaveLength(2))
    expect(api.callsTo('POST /api/v1/sessions')[1].path).toBe('/api/v1/sessions?sourceMode=PERSONAL')
  })

  it('does nothing when the active source is clicked again', async () => {
    chatApi()
    render(<ChatPage />, { wrapper: SignedIn })
    const user = userEvent.setup()
    await send('first', user)
    await screen.findByText('Try a light soup')

    await user.click(screen.getByRole('button', { name: 'Public' }))

    expect(screen.getByText('Try a light soup')).toBeInTheDocument()
  })

  it('new chat resets the conversation and starts a new session', async () => {
    const api = chatApi()
    render(<ChatPage />, { wrapper: SignedIn })
    const user = userEvent.setup()
    await send('first', user)
    await screen.findByText('Try a light soup')

    await user.click(screen.getByRole('button', { name: 'New chat' }))

    expect(screen.queryByText('Try a light soup')).not.toBeInTheDocument()
    await send('second', user)
    await waitFor(() => expect(api.callsTo('POST /api/v1/sessions')).toHaveLength(2))
  })
})
