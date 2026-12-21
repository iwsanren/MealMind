import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { describe, expect, it } from 'vitest'
import { SignedIn, SignedOut } from '../test/auth'
import { failWith, gate, mockApi } from '../test/mockApi'
import { FeedbackButtons } from './FeedbackButtons'

describe('FeedbackButtons', () => {
  it('offers a visitor the login, with the way back, instead of buttons that cannot work', () => {
    const api = mockApi({})
    render(
      <MemoryRouter initialEntries={['/meals/public?x=1']}>
        <SignedOut>
          <FeedbackButtons mealId={4} />
        </SignedOut>
      </MemoryRouter>,
    )

    expect(screen.getByRole('link', { name: 'Log in to rate' })).toHaveAttribute(
      'href',
      '/login?next=%2Fmeals%2Fpublic%3Fx%3D1',
    )
    expect(screen.queryByRole('button')).not.toBeInTheDocument()
    expect(api.calls).toHaveLength(0)
  })

  it('sends a like as rating 5 for the given session', async () => {
    const api = mockApi({ 'POST /api/v1/feedback': undefined })
    render(<FeedbackButtons mealId={4} sessionId="sess_given" />, { wrapper: SignedIn })

    await userEvent.click(screen.getByRole('button', { name: 'Like' }))

    expect(api.callsTo('POST /api/v1/feedback')[0].body).toEqual({
      sessionId: 'sess_given',
      itemId: 4,
      action: 'LIKE',
      rating: 5,
      reason: '',
    })
  })

  it('sends a dislike as rating 2', async () => {
    const api = mockApi({ 'POST /api/v1/feedback': undefined })
    render(<FeedbackButtons mealId={4} sessionId="sess_given" />, { wrapper: SignedIn })

    await userEvent.click(screen.getByRole('button', { name: 'Dislike' }))

    expect(api.callsTo('POST /api/v1/feedback')[0].body).toMatchObject({ action: 'DISLIKE', rating: 2 })
  })

  it('creates a session first when none is given and the browser has none', async () => {
    const api = mockApi({
      'POST /api/v1/sessions': { sessionId: 'sess_created' },
      'POST /api/v1/feedback': undefined,
    })
    render(<FeedbackButtons mealId={4} />, { wrapper: SignedIn })

    await userEvent.click(screen.getByRole('button', { name: 'Like' }))

    expect(api.callsTo('POST /api/v1/sessions')).toHaveLength(1)
    expect(api.callsTo('POST /api/v1/feedback')[0].body).toMatchObject({ sessionId: 'sess_created' })
  })

  it('shows the API error and lets the user try again', async () => {
    let attempt = 0
    mockApi({ 'POST /api/v1/feedback': () => (++attempt === 1 ? failWith(500) : undefined) })
    render(<FeedbackButtons mealId={4} sessionId="s" />, { wrapper: SignedIn })
    const user = userEvent.setup()

    await user.click(screen.getByRole('button', { name: 'Like' }))
    expect(await screen.findByText(/failed with status 500/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Like' })).toBeEnabled()

    await user.click(screen.getByRole('button', { name: 'Like' }))
    await screen.findByRole('button', { name: 'Like' })
    expect(screen.queryByText(/failed with status/)).not.toBeInTheDocument()
  })

  it('shows a generic message when the failure is not an API error', async () => {
    mockApi({ 'POST /api/v1/feedback': () => { throw new Error('boom') } })
    render(<FeedbackButtons mealId={4} sessionId="s" />, { wrapper: SignedIn })

    await userEvent.click(screen.getByRole('button', { name: 'Like' }))

    expect(await screen.findByText('Failed to submit feedback.')).toBeInTheDocument()
  })

  it('disables both buttons while a request is running', async () => {
    const answerGate = gate()
    mockApi({
      'POST /api/v1/feedback': async () => {
        await answerGate.opened
        return undefined
      },
    })
    render(<FeedbackButtons mealId={4} sessionId="s" />, { wrapper: SignedIn })

    await userEvent.click(screen.getByRole('button', { name: 'Like' }))

    expect(screen.getByRole('button', { name: 'Like' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Dislike' })).toBeDisabled()
    answerGate.open()
    await waitFor(() => expect(screen.getByRole('button', { name: 'Like' })).toBeEnabled())
  })
})
