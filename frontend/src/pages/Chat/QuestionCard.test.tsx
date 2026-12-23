import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import type { BudgetQuestion } from '../../api/session'
import { SignedIn } from '../../test/auth'
import { meal } from '../../test/fixtures'
import { failWith, gate, mockApi } from '../../test/mockApi'
import ChatPage from './index'
import { QuestionCard } from './QuestionCard'

const question = (extra: Partial<BudgetQuestion> = {}): BudgetQuestion => ({
  threadId: 'run_1',
  currentMaxPrice: 3,
  excludedAllergens: ['shellfish'],
  suggestedMaxPrices: [7, 9],
  maxAllowedPrice: 1000,
  ...extra,
})

const button = (name: string | RegExp) => screen.getByRole('button', { name })
const amountField = () => screen.getByLabelText(/Another amount/)

describe('QuestionCard', () => {
  function card(extra: Partial<BudgetQuestion> = {}, state: 'open' | 'busy' | 'closed' = 'open') {
    const onAnswer = vi.fn()
    render(<QuestionCard question={question(extra)} state={state} onAnswer={onAnswer} />)
    return onAnswer
  }

  it('shows the budget and the allergens that stay excluded', () => {
    card()
    expect(screen.getByText('€3.00')).toBeInTheDocument()
    expect(screen.getByText('shellfish')).toBeInTheDocument()
  })

  it('says so when no allergen is excluded, and leaves out an empty list of amounts', () => {
    card({ excludedAllergens: [], suggestedMaxPrices: [] })
    expect(screen.getByText('No allergens')).toBeInTheDocument()
    expect(screen.queryByText('Raise it to')).not.toBeInTheDocument()
    expect(amountField()).toBeEnabled()
  })

  it('answers with a suggested amount and the comment', async () => {
    const onAnswer = card()
    await userEvent.type(screen.getByLabelText(/Comment/), '  it is a treat ')
    await userEvent.click(button('€7.00'))
    expect(onAnswer).toHaveBeenCalledWith({
      threadId: 'run_1',
      decision: 'raise_budget',
      maxPrice: 7,
      note: 'it is a treat',
    })
  })

  it('takes an own amount with the keyboard alone', async () => {
    const onAnswer = card()
    await userEvent.type(amountField(), '12.5{Enter}')
    expect(onAnswer).toHaveBeenCalledWith({
      threadId: 'run_1',
      decision: 'raise_budget',
      maxPrice: 12.5,
      note: undefined,
    })
  })

  it.each(['', '3', '2', '-5', '1000.01'])('refuses the amount "%s" and says what is allowed', async (value) => {
    const onAnswer = card()
    if (value) await userEvent.type(amountField(), value)
    await userEvent.click(button('Use this amount'))
    expect(screen.getByRole('alert')).toHaveTextContent('above €3.00 and up to €1,000.00')
    expect(amountField()).toBeInvalid()
    expect(onAnswer).not.toHaveBeenCalled()
  })

  it('declines without an amount', async () => {
    const onAnswer = card()
    await userEvent.click(button(/No thanks/))
    expect(onAnswer).toHaveBeenCalledWith({ threadId: 'run_1', decision: 'decline', note: undefined })
  })

  it.each(['busy', 'closed'] as const)('cannot be used while it is %s', (state) => {
    card({}, state)
    for (const control of [...screen.getAllByRole('button'), amountField()]) expect(control).toBeDisabled()
    expect(screen.queryByText('This question is closed.') !== null).toBe(state === 'closed')
  })
})

describe('ChatPage with a question', () => {
  const RECOMMEND = 'POST /api/v1/sessions/sess_1/recommend'
  const RESUME = 'POST /api/v1/sessions/sess_1/recommend/resume'
  const reply = (extra: Record<string, unknown> = {}) => ({
    sessionId: 'sess_1',
    source: 'AGENT',
    fallbackReason: null,
    text: 'Good fit',
    meals: [],
    traceId: 'run_1',
    question: null,
    ...extra,
  })
  const asks = (extra: Partial<BudgetQuestion> = {}) =>
    reply({ text: 'Do you want to raise the budget?', traceId: null, question: question(extra) })

  async function askedChat(routes: Parameters<typeof mockApi>[0]) {
    const api = mockApi({ 'POST /api/v1/sessions': { sessionId: 'sess_1' }, [RECOMMEND]: asks(), ...routes })
    render(<ChatPage />, { wrapper: SignedIn })
    await say('dinner under 3 euros')
    await screen.findByText('Do you want to raise the budget?')
    return api
  }

  async function say(text: string) {
    await userEvent.type(screen.getByPlaceholderText(/in the mood/), text)
    await userEvent.click(button('Send'))
  }

  it('sends the answer, shows it as a chat line and then the recommendation', async () => {
    const api = await askedChat({ [RESUME]: reply({ meals: [meal({ id: 3, name: 'Miso soup' })] }) })

    await userEvent.click(button('€7.00'))

    expect(await screen.findByRole('heading', { name: 'Miso soup' })).toBeInTheDocument()
    expect(screen.getByText('Raise my budget to €7.00.')).toBeInTheDocument()
    expect(screen.getByText('AI agent · trace run_1')).toBeInTheDocument()
    expect(api.callsTo(RESUME)[0].body).toEqual({ threadId: 'run_1', decision: 'raise_budget', maxPrice: 7 })
    expect(screen.getByText('This question is closed.')).toBeInTheDocument()
  })

  it('shows a decline with its comment', async () => {
    await askedChat({ [RESUME]: reply({ text: 'Nothing fits.' }) })
    await userEvent.type(screen.getByLabelText(/Comment/), 'I will cook')
    await userEvent.click(button(/No thanks/))
    expect(await screen.findByText('Nothing fits.')).toBeInTheDocument()
    expect(screen.getByText('Keep my budget. I will cook')).toBeInTheDocument()
  })

  it('locks the card while the answer is on its way, so it cannot be sent twice', async () => {
    const answer = gate()
    const api = await askedChat({
      [RESUME]: async () => {
        await answer.opened
        return reply()
      },
    })

    await userEvent.click(button('€7.00'))
    expect(button('€9.00')).toBeDisabled()
    await userEvent.click(button('€9.00'))
    answer.open()

    expect(await screen.findByText('Good fit')).toBeInTheDocument()
    expect(api.callsTo(RESUME)).toHaveLength(1)
  })

  it('opens the new question and closes the old one when the agent asks again', async () => {
    await askedChat({ [RESUME]: asks({ currentMaxPrice: 7, suggestedMaxPrices: [11] }) })
    await userEvent.click(button('€7.00'))
    expect(await screen.findByRole('button', { name: '€11.00' })).toBeEnabled()
    expect(button('€9.00')).toBeDisabled()
  })

  it('closes the question when a new message is answered', async () => {
    let first = true
    await askedChat({
      [RECOMMEND]: () => {
        const answer = first ? asks() : reply({ text: 'Porridge it is' })
        first = false
        return answer
      },
    })
    await say('breakfast instead')
    await screen.findByText('Porridge it is')
    expect(button('€7.00')).toBeDisabled()
  })

  it('keeps the question open after the safety reply', async () => {
    await askedChat({ [RESUME]: reply({ source: 'RISK_GUARD', text: 'Please see a doctor', traceId: null }) })
    await userEvent.click(button('€7.00'))
    await screen.findByText('Please see a doctor')
    expect(button('€7.00')).toBeEnabled()
  })

  it.each([404, 409])('closes the question and says why after a %s', async (status) => {
    await askedChat({ [RESUME]: failWith(status, 'This question has expired.') })
    await userEvent.click(button('€7.00'))
    expect(await screen.findByText('This question has expired.')).toBeInTheDocument()
    expect(button('€7.00')).toBeDisabled()
  })

  it('lets the user try again after a limit', async () => {
    await askedChat({ [RESUME]: failWith(429, 'Too many requests. Please try again in 6 seconds.') })
    await userEvent.click(button('€7.00'))
    expect(await screen.findByText(/again in 6 seconds/)).toBeInTheDocument()
    await waitFor(() => expect(button('€7.00')).toBeEnabled())
  })

  it('forgets the question in a new chat', async () => {
    await askedChat({})
    await userEvent.click(button('New chat'))
    expect(screen.queryByRole('form', { name: 'Budget question' })).not.toBeInTheDocument()
  })
})
