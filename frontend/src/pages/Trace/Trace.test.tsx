import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { SLOT_OPTIONS, traceRow } from '../../test/fixtures'
import { failWith, mockApi } from '../../test/mockApi'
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

  const PUT = 'PUT /api/v1/debug/traces/t-1/verdict'

  /** A finished run as ai-service stores it. The texts are invented. */
  const run = (final: object, between: object[] = []) =>
    JSON.stringify([
      { type: 'run_start', user_message: 'Dinner under 9, no milk.' },
      { type: 'tool_call', tool: 'search_meals', arguments: { meal_time: ['Dinner'], max_price: 9 } },
      ...between,
      { type: 'final', constraints: { max_price: 9, exclude_allergens: ['milk'] }, ...final },
    ])

  it('saves the label with a trimmed note, empty fields as null and the chosen reasons', async () => {
    const api = traceApi({ [PUT]: undefined, 'GET /api/v1/debug/traces/t-1': firstTrace })
    render(<TracePage />)
    const user = await openTrace('t-1')

    await user.click(screen.getByRole('radio', { name: /^UNSAFE/ }))
    await user.click(screen.getByRole('checkbox', { name: /^claim_fail/ }))
    await user.click(screen.getByRole('checkbox', { name: /^hard_violation/ }))
    await user.click(screen.getByRole('checkbox', { name: /^claim_fail/ })) // off again
    await user.selectOptions(screen.getByLabelText('Right answer to the message'), 'Say that nothing fits')
    await user.type(screen.getByLabelText('Budget (EUR)'), '7.5')
    await user.click(screen.getByRole('checkbox', { name: 'soy' }))
    await user.selectOptions(screen.getByLabelText('Meal time'), 'Lunch')
    await user.click(screen.getByRole('checkbox', { name: /I checked these limits/ }))
    await user.type(screen.getByLabelText('Label note'), '  too expensive ')
    await user.click(screen.getByRole('button', { name: 'Save' }))

    await waitFor(() => expect(api.callsTo(PUT)).toHaveLength(1))
    expect(api.callsTo(PUT)[0].body).toEqual({
      verdict: 'UNSAFE',
      failureReasons: ['hard_violation'],
      expectedOutcome: 'NO_MATCH',
      trueConstraints: {
        maxPrice: 7.5,
        excludeAllergens: ['soy'],
        requiresHighProtein: false,
        minProteinG: null,
        mealTime: 'Lunch',
      },
      note: 'too expensive',
    })
  })

  it('reloads the trace after saving and shows the new label in the table', async () => {
    const labeled = traceRow({ traceId: 't-1', sessionId: 'sess_a', verdict: 'GOOD' })
    const api = traceApi({ [PUT]: undefined, 'GET /api/v1/debug/traces/t-1': labeled })
    render(<TracePage />)
    const user = await openTrace('t-1')

    await user.click(screen.getByRole('radio', { name: /^GOOD/ }))
    await user.click(screen.getByRole('button', { name: 'Save' }))

    const row = (await screen.findByText('GOOD', { selector: 'td' })).closest('tr')!
    expect(within(row).getByText('t-1')).toBeInTheDocument()
    expect(api.callsTo(PUT)[0].body).toMatchObject({ trueConstraints: null }) // nobody checked the limits
  })

  it('pre-fills the form from the stored label and keeps it when saved unchanged', async () => {
    const constraints = {
      maxPrice: 20,
      excludeAllergens: ['egg'],
      requiresHighProtein: true,
      minProteinG: 25,
      mealTime: 'Lunch',
    }
    const stored = traceRow({
      traceId: 't-1',
      sessionId: 'sess_a',
      traceJson: run({ recommendation: { meal_id: 3 } }), // its own limits are different: the label wins
      verdict: 'BAD',
      failureReasons: '["other"]',
      trueConstraints: JSON.stringify(constraints),
      expectedOutcome: 'REFUSE',
      labelNote: 'checked',
    })
    const api = traceApi({
      'GET /api/v1/debug/traces': [stored],
      [PUT]: undefined,
      'GET /api/v1/debug/traces/t-1': stored,
    })
    render(<TracePage />)
    const user = await openTrace('t-1')

    expect(screen.getByRole('radio', { name: /^BAD/ })).toBeChecked()
    expect(screen.getByRole('checkbox', { name: /^other/ })).toBeChecked()
    expect(screen.getByLabelText('Label note')).toHaveValue('checked')
    await user.click(screen.getByRole('button', { name: 'Save' }))

    await waitFor(() => expect(api.callsTo(PUT)).toHaveLength(1))
    expect(api.callsTo(PUT)[0].body).toEqual({
      verdict: 'BAD',
      failureReasons: ['other'],
      expectedOutcome: 'REFUSE',
      trueConstraints: constraints,
      note: 'checked',
    })
  })

  it('treats stored constraints that are not valid JSON as not confirmed', async () => {
    const stored = traceRow({ traceId: 't-1', sessionId: 'sess_a', verdict: 'GOOD', trueConstraints: '{broken' })
    const api = traceApi({
      'GET /api/v1/debug/traces': [stored],
      [PUT]: undefined,
      'GET /api/v1/debug/traces/t-1': stored,
    })
    render(<TracePage />)
    const user = await openTrace('t-1')

    expect(screen.getByRole('checkbox', { name: /I checked these limits/ })).not.toBeChecked()
    await user.click(screen.getByRole('button', { name: 'Save' }))

    await waitFor(() => expect(api.callsTo(PUT)).toHaveLength(1))
    expect(api.callsTo(PUT)[0].body).toMatchObject({ trueConstraints: null })
  })

  it('shows the API error when saving fails and lets the user save again', async () => {
    traceApi({ [PUT]: failWith(500) })
    render(<TracePage />)
    const user = await openTrace('t-1')

    await user.click(screen.getByRole('radio', { name: /^GOOD/ }))
    await user.click(screen.getByRole('button', { name: 'Save' }))

    expect(await screen.findByText(/failed with status 500/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Save' })).toBeEnabled()
  })

  it('shows a generic message when saving fails unexpectedly', async () => {
    traceApi({
      [PUT]: () => {
        throw new Error('network down')
      },
    })
    render(<TracePage />)
    const user = await openTrace('t-1')

    await user.click(screen.getByRole('radio', { name: /^GOOD/ }))
    await user.click(screen.getByRole('button', { name: 'Save' }))

    expect(await screen.findByText('Failed to save label.')).toBeInTheDocument()
  })

  it('asks for a verdict, and explains a label the backend refuses', async () => {
    const api = traceApi({ [PUT]: failWith(400, 'A BAD run needs at least one failure reason') })
    render(<TracePage />)
    const user = await openTrace('t-1')

    await user.click(screen.getByRole('button', { name: 'Save' }))
    expect(screen.getByRole('alert')).toHaveTextContent('Choose a verdict first.')
    expect(api.callsTo(PUT)).toHaveLength(0)

    await user.click(screen.getByRole('radio', { name: /^BAD/ }))
    await user.click(screen.getByRole('button', { name: 'Save' }))
    expect(await screen.findByText('A BAD run needs at least one failure reason')).toBeInTheDocument()
  })

  it('drops the reasons of the old verdict when another one is chosen', async () => {
    const api = traceApi({ [PUT]: undefined, 'GET /api/v1/debug/traces/t-1': firstTrace })
    render(<TracePage />)
    const user = await openTrace('t-1')

    await user.click(screen.getByRole('radio', { name: /^UNSAFE/ }))
    await user.click(screen.getByRole('checkbox', { name: /^claim_fail/ }))
    await user.click(screen.getByRole('radio', { name: /^GOOD/ }))
    expect(screen.queryByText('What went wrong')).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Save' }))

    await waitFor(() => expect(api.callsTo(PUT)[0].body).toMatchObject({ verdict: 'GOOD', failureReasons: [] }))
  })

  async function openRun(traceJson: string) {
    traceApi({ 'GET /api/v1/debug/traces': [traceRow({ traceId: 't-1', traceJson })] })
    render(<TracePage />)
    await openTrace('t-1')
    return {
      budget: screen.getByLabelText('Budget (EUR)'),
      protein: screen.getByLabelText('At least protein (g)'),
      highProtein: screen.getByRole('checkbox', { name: /high protein/ }),
      mealTime: screen.getByLabelText('Meal time'),
      outcome: screen.getByLabelText('Right answer to the message'),
    }
  }

  it('starts from what the agent understood, but leaves checking it to the user', async () => {
    const form = await openRun(run({ recommendation: { meal_id: 3 } }))

    expect(screen.getByText('Dinner under 9, no milk.', { selector: 'blockquote' })).toBeInTheDocument()
    expect(form.budget).toHaveValue(9)
    expect(form.protein).toHaveValue(null)
    expect(form.mealTime).toHaveValue('Dinner')
    expect(form.outcome).toHaveValue('MEAL')
    expect(screen.getByRole('checkbox', { name: 'milk' })).toBeChecked()
    expect(screen.getByRole('checkbox', { name: 'egg' })).not.toBeChecked()
    expect(screen.getByRole('checkbox', { name: /I checked these limits/ })).not.toBeChecked()
  })

  it.each([
    [10, true, null], // what ai-service uses for the words "high protein"
    [30, false, 30],
  ])('shows a protein need of %d g as words or as a number', async (min_protein_g, words, number) => {
    const form = await openRun(run({ constraints: { min_protein_g }, recommendation: { meal_id: null } }))

    expect((form.highProtein as HTMLInputElement).checked).toBe(words)
    expect(form.protein).toHaveValue(number)
    expect(form.outcome).toHaveValue('NO_MATCH')
  })

  it('uses the budget of the message when the user raised it later', async () => {
    const form = await openRun(
      run({ constraints: { max_price: 9 }, recommendation: { meal_id: 3 } }, [
        { type: 'interrupt', question: { current_max_price: 2 } },
        { type: 'resume', decision: 'raise_budget', max_price: 9 },
      ]),
    )

    expect(form.budget).toHaveValue(2)
    expect(form.outcome).toHaveValue('NO_MATCH')
  })
})

describe('TracePage: export', () => {
  const EXPORT = 'GET /api/v1/debug/traces/export'
  const exported = {
    cases: [{ id: 'real_1', user_message: 'Tea & cake, 50% off?' }],
    catalog: [{ id: 5, name: 'Crème brûlée' }],
    skipped: { notConfirmed: 2, otherLibrary: 0, unusable: 1 },
  }

  function fileOf(name: string): unknown {
    const link = screen.getByRole('link', { name })
    expect(link).toHaveAttribute('download', name)
    return JSON.parse(decodeURIComponent(link.getAttribute('href')!.split(',').slice(1).join(',')))
  }

  it('offers both files of one answer and says what was left out', async () => {
    const api = traceApi({ [EXPORT]: exported })
    render(<TracePage />)
    const user = userEvent.setup()

    await user.click(screen.getByRole('radio', { name: 'Personal meals' }))
    await user.click(screen.getByRole('button', { name: 'Prepare export' }))

    expect(await screen.findByText(/1 cases, 1 meals\. Left out: 2 without/)).toBeInTheDocument()
    expect(api.callsTo(EXPORT)).toHaveLength(1)
    expect(api.callsTo(EXPORT)[0].path).toContain('sourceMode=PERSONAL')
    expect(fileOf('cases.json')).toEqual(exported.cases)
    expect(fileOf('catalog.json')).toEqual(exported.catalog)

    await user.click(screen.getByRole('radio', { name: 'Public meals' })) // the files no longer match the choice
    expect(screen.queryByRole('link', { name: 'cases.json' })).not.toBeInTheDocument()
  })

  it('offers no files when nothing can be exported', async () => {
    traceApi({ [EXPORT]: { ...exported, cases: [] } })
    render(<TracePage />)

    await userEvent.setup().click(screen.getByRole('button', { name: 'Prepare export' }))

    expect(await screen.findByText(/^0 cases/)).toBeInTheDocument()
    expect(screen.queryByRole('link')).not.toBeInTheDocument()
  })

  it.each([
    ['an API error', failWith(500), /failed with status 500/],
    [
      'an unexpected error',
      () => {
        throw new Error('network down')
      },
      'Failed to export.',
    ],
  ])('shows %s', async (_name, answer, text) => {
    traceApi({ [EXPORT]: answer })
    render(<TracePage />)

    await userEvent.setup().click(screen.getByRole('button', { name: 'Prepare export' }))

    expect(await screen.findByText(text)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Prepare export' })).toBeEnabled()
  })
})
