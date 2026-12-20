import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { SLOT_OPTIONS, traceRow } from '../../test/fixtures'
import { failWith, mockApi } from '../../test/mockApi'
import { enabledButton } from '../../test/queries'
import TracePage from './index'

const firstTrace = traceRow({ traceId: 't-1', sessionId: 'sess_a', status: 'SUCCESS', eventCount: 2 })
const secondTrace = traceRow({
  traceId: 't-2',
  sessionId: 'sess_b',
  status: 'FAILED',
  durationMs: null,
  errorMessage: 'agent timed out',
  expectedIntent: 'RECOMMEND',
  labelNote: 'second note',
  traceJson: 'not json at all',
})

function traceApi(extra: Record<string, unknown> = {}) {
  return mockApi({
    'GET /api/v1/slot-options': SLOT_OPTIONS,
    'GET /api/v1/debug/traces': [firstTrace, secondTrace],
    'GET /api/v1/debug/sessions/sess_a/traces': [firstTrace],
    ...extra,
  })
}

const searchButton = () => screen.getByRole('button', { name: 'Search' })

async function search(user = userEvent.setup()) {
  await user.click(searchButton())
  return user
}

function queryOf(path: string) {
  return new URLSearchParams(path.split('?')[1])
}

describe('TracePage: searching', () => {
  it('asks the user to run a search before anything is listed', async () => {
    traceApi()
    render(<TracePage />)

    expect(screen.getByText('Run a search on the left to see traces.')).toBeInTheDocument()
  })

  it('searches by time range and adds seconds to the timestamps', async () => {
    const api = traceApi()
    render(<TracePage />)

    await search()

    await screen.findByText('t-1')
    const query = queryOf(api.callsTo('GET /api/v1/debug/traces')[0].path)
    expect(query.get('startAt')).toMatch(/^\d{4}-\d\d-\d\dT\d\d:\d\d:00$/)
    expect(query.get('endAt')).toMatch(/^\d{4}-\d\d-\d\dT\d\d:\d\d:00$/)
    expect(query.get('limit')).toBe('50')
    expect(query.has('onlyUnlabeled')).toBe(false)
  })

  it('sends the times, the limit and the unlabeled filter the user chose', async () => {
    const api = traceApi()
    const { container } = render(<TracePage />)
    const [start, end] = Array.from(container.querySelectorAll('input[type="datetime-local"]'))
    const user = userEvent.setup()

    fireEvent.change(start, { target: { value: '2026-01-01T08:30' } })
    fireEvent.change(end, { target: { value: '2026-01-02T09:45' } })
    fireEvent.change(screen.getByRole('spinbutton'), { target: { value: '20' } })
    await user.selectOptions(screen.getByRole('combobox'), 'unlabeled')
    await search(user)

    await screen.findByText('t-1')
    const query = queryOf(api.callsTo('GET /api/v1/debug/traces')[0].path)
    expect(query.get('startAt')).toBe('2026-01-01T08:30:00')
    expect(query.get('endAt')).toBe('2026-01-02T09:45:00')
    expect(query.get('limit')).toBe('20')
    expect(query.get('onlyUnlabeled')).toBe('true')
  })

  it('falls back to a limit of 1 when the limit field is cleared', async () => {
    const api = traceApi()
    render(<TracePage />)
    const user = userEvent.setup()

    await user.clear(screen.getByRole('spinbutton'))
    await search(user)

    await screen.findByText('t-1')
    expect(queryOf(api.callsTo('GET /api/v1/debug/traces')[0].path).get('limit')).toBe('1')
  })

  it('searches by session id and ignores the time range', async () => {
    const api = traceApi()
    render(<TracePage />)
    const user = userEvent.setup()

    await user.type(screen.getByPlaceholderText('sess_...'), ' sess_a ')
    expect(screen.getByText(/Ignored when searching by Session ID/)).toBeInTheDocument()
    await search(user)

    await screen.findByText('t-1')
    expect(api.callsTo('GET /api/v1/debug/traces')).toHaveLength(0)
    expect(api.callsTo('GET /api/v1/debug/sessions/sess_a/traces')[0].path).toContain('limit=50')
    expect(screen.queryByText('t-2')).not.toBeInTheDocument()
  })

  it('lists the traces with status, events, duration and label', async () => {
    traceApi()
    render(<TracePage />)

    await search()

    const rows = await screen.findAllByRole('row')
    expect(rows).toHaveLength(3)
    expect(within(rows[1]).getByText('SUCCESS')).toBeInTheDocument()
    expect(within(rows[1]).getByText('1234 ms')).toBeInTheDocument()
    expect(within(rows[2]).getByText('FAILED')).toBeInTheDocument()
    expect(within(rows[2]).getByText('RECOMMEND')).toBeInTheDocument()
  })

  it('says so when a search finds nothing', async () => {
    traceApi({ 'GET /api/v1/debug/traces': [] })
    render(<TracePage />)

    await search()

    expect(await screen.findByText('No traces match this search.')).toBeInTheDocument()
  })

  it('shows the API error of a failed search', async () => {
    traceApi({ 'GET /api/v1/debug/traces': failWith(500) })
    render(<TracePage />)

    await search()

    expect(await screen.findByText(/failed with status 500/)).toBeInTheDocument()
    expect(searchButton()).toBeEnabled()
  })

  it('shows a generic message for an unexpected search error', async () => {
    traceApi({
      'GET /api/v1/debug/traces': () => {
        throw new Error('network down')
      },
    })
    render(<TracePage />)

    await search()

    expect(await screen.findByText('Failed to search traces.')).toBeInTheDocument()
  })
})

describe('TracePage: one trace', () => {
  async function openTrace(id: string) {
    const user = userEvent.setup()
    await search(user)
    await user.click(await screen.findByText(id))
    return user
  }

  it('asks the user to select a trace after a search', async () => {
    traceApi()
    render(<TracePage />)

    await search()

    expect(await screen.findByText('Select a trace from the table to see its detail.')).toBeInTheDocument()
  })

  it('shows the details and the pretty-printed trace JSON of the selected trace', async () => {
    traceApi()
    render(<TracePage />)

    await openTrace('t-1')

    expect(screen.getByText('sess_a', { selector: 'span.font-mono' })).toBeInTheDocument()
    expect(screen.getByText(/"round": 1/)).toBeInTheDocument()
    expect(screen.getByText('1234 ms', { selector: 'span.text-text-primary' })).toBeInTheDocument()
  })

  it('shows the raw text when the trace JSON is invalid, and the error and missing duration', async () => {
    traceApi()
    render(<TracePage />)

    await openTrace('t-2')

    expect(screen.getByText('not json at all')).toBeInTheDocument()
    expect(screen.getByText('Error: agent timed out')).toBeInTheDocument()
    expect(screen.getByText('—', { selector: 'span.text-text-primary' })).toBeInTheDocument()
  })

  it('shows the label form of the newly selected trace, not the previous one', async () => {
    traceApi()
    render(<TracePage />)

    const user = await openTrace('t-2')
    expect(screen.getByLabelText('Label note')).toHaveValue('second note')
    await user.click(screen.getByText('t-1'))

    expect(screen.getByLabelText('Label note')).toHaveValue('')
  })

  it('keeps showing "Loading slot options..." when the slot options cannot be loaded', async () => {
    // Current behaviour: the failure is swallowed, so the label form never appears.
    traceApi({ 'GET /api/v1/slot-options': failWith(500) })
    render(<TracePage />)

    await openTrace('t-1')

    expect(screen.getByText('Loading slot options...')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Save' })).not.toBeInTheDocument()
  })
})

describe('TracePage: labeling', () => {
  async function openTrace(id: string) {
    const user = userEvent.setup()
    await search(user)
    await user.click(await screen.findByText(id))
    return user
  }

  it('saves the label with trimmed text, empty fields as null and the chosen slots', async () => {
    const api = traceApi({ 'PUT /api/v1/debug/traces/t-1/label': undefined, 'GET /api/v1/debug/traces/t-1': firstTrace })
    render(<TracePage />)
    const user = await openTrace('t-1')

    await user.type(screen.getByLabelText('Expected intent'), '  RECOMMEND ')
    await user.type(screen.getByLabelText('Label note'), 'looks right')
    await user.click(enabledButton('Lunch'))
    await user.click(screen.getByRole('button', { name: 'Save' }))

    await waitFor(() => expect(api.callsTo('PUT /api/v1/debug/traces/t-1/label')).toHaveLength(1))
    expect(api.callsTo('PUT /api/v1/debug/traces/t-1/label')[0].body).toEqual({
      expectedIntent: 'RECOMMEND',
      expectedClarifyAction: null,
      labelNote: 'looks right',
      expectedSlots: {
        mealTime: ['Lunch'],
        mood: [],
        scene: [],
        healthGoal: [],
        cuisine: [],
        taste: [],
        convenience: [],
      },
    })
  })

  it('reloads the trace after saving and shows the new label in the table', async () => {
    const labeled = traceRow({ traceId: 't-1', sessionId: 'sess_a', expectedIntent: 'ASK_FIRST' })
    traceApi({ 'PUT /api/v1/debug/traces/t-1/label': undefined, 'GET /api/v1/debug/traces/t-1': labeled })
    render(<TracePage />)
    const user = await openTrace('t-1')

    await user.type(screen.getByLabelText('Expected intent'), 'ASK_FIRST')
    await user.click(screen.getByRole('button', { name: 'Save' }))

    const row = (await screen.findByText('ASK_FIRST', { selector: 'td' })).closest('tr')!
    expect(within(row).getByText('t-1')).toBeInTheDocument()
  })

  it('pre-fills the form from the stored label and keeps the stored slots when saved unchanged', async () => {
    const stored = traceRow({
      traceId: 't-1',
      sessionId: 'sess_a',
      expectedIntent: 'RECOMMEND',
      expectedClarifyAction: 'NONE',
      labelNote: 'checked',
      expectedSlots: JSON.stringify({ mealTime: ['Dinner'], taste: ['Spicy'] }),
    })
    const api = traceApi({
      'GET /api/v1/debug/traces': [stored],
      'PUT /api/v1/debug/traces/t-1/label': undefined,
      'GET /api/v1/debug/traces/t-1': stored,
    })
    render(<TracePage />)
    const user = await openTrace('t-1')

    expect(screen.getByLabelText('Expected intent')).toHaveValue('RECOMMEND')
    expect(screen.getByLabelText('Expected clarify action')).toHaveValue('NONE')
    expect(screen.getByLabelText('Label note')).toHaveValue('checked')
    await user.click(screen.getByRole('button', { name: 'Save' }))

    await waitFor(() => expect(api.callsTo('PUT /api/v1/debug/traces/t-1/label')).toHaveLength(1))
    expect(api.callsTo('PUT /api/v1/debug/traces/t-1/label')[0].body).toMatchObject({
      expectedSlots: { mealTime: ['Dinner'], taste: ['Spicy'], mood: [] },
    })
  })

  it('treats stored slots that are not valid JSON as no slots', async () => {
    const stored = traceRow({ traceId: 't-1', sessionId: 'sess_a', expectedSlots: '{broken' })
    const api = traceApi({
      'GET /api/v1/debug/traces': [stored],
      'PUT /api/v1/debug/traces/t-1/label': undefined,
      'GET /api/v1/debug/traces/t-1': stored,
    })
    render(<TracePage />)
    const user = await openTrace('t-1')

    await user.click(screen.getByRole('button', { name: 'Save' }))

    await waitFor(() => expect(api.callsTo('PUT /api/v1/debug/traces/t-1/label')).toHaveLength(1))
    expect(api.callsTo('PUT /api/v1/debug/traces/t-1/label')[0].body).toMatchObject({
      expectedSlots: { mealTime: [], taste: [] },
    })
  })

  it('shows the API error when saving fails and lets the user save again', async () => {
    traceApi({ 'PUT /api/v1/debug/traces/t-1/label': failWith(500) })
    render(<TracePage />)
    const user = await openTrace('t-1')

    await user.click(screen.getByRole('button', { name: 'Save' }))

    expect(await screen.findByText(/failed with status 500/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Save' })).toBeEnabled()
  })

  it('shows a generic message when saving fails unexpectedly', async () => {
    traceApi({
      'PUT /api/v1/debug/traces/t-1/label': () => {
        throw new Error('network down')
      },
    })
    render(<TracePage />)
    const user = await openTrace('t-1')

    await user.click(screen.getByRole('button', { name: 'Save' }))

    expect(await screen.findByText('Failed to save label.')).toBeInTheDocument()
  })
})
