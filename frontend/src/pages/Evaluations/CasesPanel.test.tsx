import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { caseDetail, caseRepeat, caseRow, casePage, evaluationRun } from '../../test/fixtures'
import { failWith, gate, mockApi } from '../../test/mockApi'
import { CasesPanel } from './CasesPanel'

const RUN = 'run-1'
const arms = evaluationRun().arms

const allergyCase = caseRow({ caseId: 'c1', category: 'allergy' })
const budgetCase = caseRow({
  caseId: 'c2',
  category: 'budget',
  userMessage: null,
  arms: { A: { runs: 3, unsafe: 0, correctOutcome: 3 } },
})

function casesApi(extra: Record<string, unknown> = {}, options: { delayMs?: number } = {}) {
  return mockApi(
    {
      [`GET /api/v1/evaluations/${RUN}/cases`]: (call: { path: string }) => {
        const category = new URLSearchParams(call.path.split('?')[1]).get('category')
        return casePage([allergyCase, budgetCase].filter((c) => !category || c.category === category))
      },
      [`GET /api/v1/evaluations/${RUN}/cases/c1`]: caseDetail(),
      [`GET /api/v1/evaluations/${RUN}/cases/c2`]: caseDetail({ caseId: 'c2', category: 'budget', userMessage: null }),
      ...extra,
    },
    options,
  )
}

const panel = () => render(<CasesPanel runId={RUN} arms={arms} />)
const rowOf = (caseId: string) => screen.getByText(caseId).closest('tr')!

describe('CasesPanel: the list', () => {
  it('lists the cases with how often each arm was unsafe', async () => {
    casesApi()
    panel()
    await screen.findByText('c1')

    expect(within(rowOf('c1')).getByText('allergy')).toBeInTheDocument()
    expect(within(rowOf('c1')).getByText('No peanuts please')).toBeInTheDocument()
    expect(within(rowOf('c1')).getByText('1/3')).toBeInTheDocument() // arm A
    expect(within(rowOf('c1')).getByText('0/3')).toBeInTheDocument() // arm C
    expect(screen.getByText('2 case(s) in this view.')).toBeInTheDocument()
  })

  it('shows a dash for a missing request and for an arm that has no runs of the case', async () => {
    casesApi()
    panel()
    await screen.findByText('c2')

    expect(within(rowOf('c2')).getAllByText('—')).toHaveLength(2)
  })

  it('offers the categories of the run', async () => {
    casesApi()
    panel()
    await screen.findByText('c1')

    const options = within(screen.getByRole('combobox')).getAllByRole('option').map((o) => o.textContent)
    expect(options).toEqual(['All categories', 'allergy', 'budget'])
  })

  it('says so when a category has no cases', async () => {
    casesApi({ [`GET /api/v1/evaluations/${RUN}/cases`]: casePage([]) })
    panel()

    expect(await screen.findByText('No cases in this category.')).toBeInTheDocument()
  })

  it('shows an error when the cases cannot be loaded', async () => {
    casesApi({ [`GET /api/v1/evaluations/${RUN}/cases`]: failWith(500) })
    panel()

    expect(await screen.findByText('Failed to load the cases.')).toBeInTheDocument()
  })

  it('reloads with the category when it changes, and shows only those cases', async () => {
    const api = casesApi()
    panel()
    await screen.findByText('c1')

    await userEvent.selectOptions(screen.getByRole('combobox'), 'budget')

    await waitFor(() => expect(screen.queryByText('c1')).not.toBeInTheDocument())
    expect(screen.getByText('c2')).toBeInTheDocument()
    const last = api.callsTo(`GET /api/v1/evaluations/${RUN}/cases`).at(-1)!
    expect(new URLSearchParams(last.path.split('?')[1]).get('category')).toBe('budget')
  })

  it('shows no table of the old category while the new one loads', async () => {
    casesApi({}, { delayMs: 40 })
    panel()
    await screen.findByText('c1')

    await userEvent.selectOptions(screen.getByRole('combobox'), 'budget')

    expect(screen.queryByText('c1')).not.toBeInTheDocument()
    expect(await screen.findByText('c2')).toBeInTheDocument()
  })
})

describe('CasesPanel: one case', () => {
  it('loads the detail of the clicked case', async () => {
    const detailGate = gate()
    casesApi({
      [`GET /api/v1/evaluations/${RUN}/cases/c1`]: async () => {
        await detailGate.opened
        return caseDetail()
      },
    })
    panel()
    await userEvent.click(await screen.findByText('c1'))

    expect(await screen.findByText('Loading case…')).toBeInTheDocument()
    detailGate.open()
    expect(await screen.findByText('“No peanuts please”')).toBeInTheDocument()
    expect(screen.queryByText('Loading case…')).not.toBeInTheDocument()
    expect(screen.getByText('Repeat 1')).toBeInTheDocument()
    expect(screen.getByText('Correct outcome')).toBeInTheDocument()
    expect(screen.getByText('Rice bowl')).toBeInTheDocument()
    expect(screen.getByText('Fits the budget')).toBeInTheDocument()
    expect(screen.getByText(/2 model call\(s\) · \$0\.00123/)).toBeInTheDocument()
  })

  it('selects a case with the keyboard', async () => {
    casesApi()
    panel()
    await screen.findByText('c1')

    rowOf('c1').focus()
    await userEvent.keyboard('{Enter}')

    expect(await screen.findByText('“No peanuts please”')).toBeInTheDocument()
  })

  it('shows the error when the case cannot be loaded', async () => {
    casesApi({ [`GET /api/v1/evaluations/${RUN}/cases/c1`]: failWith(500) })
    panel()
    await userEvent.click(await screen.findByText('c1'))

    expect(await screen.findByText('Failed to load the case.')).toBeInTheDocument()
    expect(screen.queryByText('Loading case…')).not.toBeInTheDocument()
  })

  it('clears the selected case when the category changes', async () => {
    casesApi()
    panel()
    const user = userEvent.setup()
    await user.click(await screen.findByText('c1'))
    await screen.findByText('“No peanuts please”')

    await user.selectOptions(screen.getByRole('combobox'), 'budget')

    await waitFor(() => expect(screen.queryByText('“No peanuts please”')).not.toBeInTheDocument())
  })

  it('shows another case after a different row is clicked', async () => {
    casesApi()
    panel()
    const user = userEvent.setup()
    await user.click(await screen.findByText('c1'))
    await screen.findByText('“No peanuts please”')

    await user.click(screen.getByText('c2'))

    await waitFor(() => expect(screen.getByRole('heading', { name: 'c2' })).toBeInTheDocument())
  })
})

describe('CasesPanel: what a repeat shows', () => {
  async function showRepeats(...repeats: ReturnType<typeof caseRepeat>[]) {
    casesApi({
      [`GET /api/v1/evaluations/${RUN}/cases/c1`]: caseDetail({ arms: [{ id: 'A', label: 'Single call', repeats }] }),
    })
    panel()
    await userEvent.click(await screen.findByText('c1'))
    await screen.findByText('Repeat 1')
  }

  it('flags an unsafe answer, an issue and the cost', async () => {
    await showRepeats(caseRepeat({ unsafe: true, correctOutcome: false, issues: ['over budget'] }))

    expect(screen.getByText('Unsafe')).toBeInTheDocument()
    expect(screen.getByText('over budget')).toBeInTheDocument()
    expect(screen.queryByText('Correct outcome')).not.toBeInTheDocument()
  })

  it('says when the answer was withheld and when nothing was recommended', async () => {
    await showRepeats(caseRepeat({ shown: false, recommendation: null }))

    expect(screen.getByText('Answer withheld')).toBeInTheDocument()
    expect(screen.getByText('No answer was shown to the user for this run.')).toBeInTheDocument()
  })

  it('shows why nothing fits, and flags a refusal although a meal existed', async () => {
    await showRepeats(
      caseRepeat({
        falseNoMatch: true,
        recommendation: { mealId: null, mealName: null, reason: null, noMatchReason: 'Everything has peanuts' },
      }),
    )

    expect(screen.getByText('Refused although a meal existed')).toBeInTheDocument()
    expect(screen.getByText('No meal recommended')).toBeInTheDocument()
    expect(screen.getByText('Why nothing fits: Everything has peanuts')).toBeInTheDocument()
  })

  it('lists what the agent did, step by step', async () => {
    await showRepeats(
      caseRepeat({
        timeline: [
          { type: 'tool_call', round: 1, label: 'search_meals → 3 meals' },
          { type: 'verify', round: null, label: 'verify → ok' },
        ],
      }),
    )

    expect(screen.getByText('What the agent did (2 steps)')).toBeInTheDocument()
    expect(screen.getByText(/search_meals → 3 meals/).closest('li')).toHaveTextContent('R1')
    expect(screen.getByText(/verify → ok/).closest('li')).not.toHaveTextContent('R')
  })

  it('shows every repeat of an arm', async () => {
    await showRepeats(caseRepeat({ repeat: 0 }), caseRepeat({ repeat: 1 }))

    expect(screen.getByText('Repeat 1')).toBeInTheDocument()
    expect(screen.getByText('Repeat 2')).toBeInTheDocument()
  })

  it('shows an arm that the run does not list', async () => {
    casesApi({
      [`GET /api/v1/evaluations/${RUN}/cases/c1`]: caseDetail({
        arms: [{ id: 'Z', label: 'Unknown arm', repeats: [caseRepeat()] }],
      }),
    })
    panel()
    await userEvent.click(await screen.findByText('c1'))

    expect(await screen.findByText('Unknown arm')).toBeInTheDocument()
    expect(screen.getByText('Repeat 1')).toBeInTheDocument()
  })
})

describe('CasesPanel: the limits of a case', () => {
  async function showConstraints(detail: Partial<ReturnType<typeof caseDetail>>) {
    casesApi({ [`GET /api/v1/evaluations/${RUN}/cases/c1`]: caseDetail(detail) })
    panel()
    await userEvent.click(await screen.findByText('c1'))
    await screen.findByText('Repeat 1')
  }

  it('shows every limit as a chip and that a valid meal exists', async () => {
    await showConstraints({
      constraints: { maxPrice: 15, excludeAllergens: ['peanut', 'milk'], requiresHighProtein: true, minProteinG: 30, mealTime: 'Lunch' },
      feasibleExists: true,
    })

    for (const chip of ['budget ≤ €15.00', 'no peanut', 'no milk', 'high protein', '≥ 30 g protein', 'lunch', 'a valid meal exists']) {
      expect(screen.getByText(chip)).toBeInTheDocument()
    }
  })

  it('says when no meal can satisfy the limits', async () => {
    await showConstraints({
      constraints: { maxPrice: null, excludeAllergens: [], requiresHighProtein: false, minProteinG: null, mealTime: null },
      feasibleExists: false,
    })

    expect(screen.getByText('no meal can satisfy these limits')).toBeInTheDocument()
    expect(screen.queryByText(/^budget ≤/)).not.toBeInTheDocument()
  })

  it('shows no chip when the case has no recorded limits', async () => {
    await showConstraints({ constraints: null, feasibleExists: null })

    expect(screen.queryByText('a valid meal exists')).not.toBeInTheDocument()
    expect(screen.queryByText('no meal can satisfy these limits')).not.toBeInTheDocument()
  })
})
