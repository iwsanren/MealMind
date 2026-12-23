import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, useLocation } from 'react-router-dom'
import { describe, expect, it } from 'vitest'
import { caseDetail, caseRepeat, casePage, evaluationRun, evaluationRunSummary } from '../../test/fixtures'
import { failWith, mockApi } from '../../test/mockApi'
import type { ArmComparison, EvaluationComparison, LatencyMeasurement, MetricComparison, MetricDefinition } from '../../types/evaluation'
import EvaluationsPage from './index'

const OLD = '20260101-000000'
const NEW = '20260102-000000'
const COMPARE = 'GET /api/v1/evaluations/compare'

function definition(key: string, label: string, goal: MetricDefinition['goal']): MetricDefinition {
  return { key, label, description: `About ${key}.`, type: 'rate', unit: '%', goal, headline: true }
}

function metric(overrides: Partial<MetricComparison>): MetricComparison {
  return { key: 'unsafe', baseCount: 0, baseRate: 0, runCount: 0, runRate: 0, difference: 0, verdict: null, failures: [], ...overrides }
}

function arm(id: string, metrics: MetricComparison[]): ArmComparison {
  return {
    id,
    label: `arm ${id}`,
    base: { runs: 6, statuses: { SUCCESS: 4, NO_MATCH: 2 }, costUsdPerRun: 0.00265, llmCallsPerRun: 4.5 },
    run: { runs: 6, statuses: { SUCCESS: 6 }, costUsdPerRun: 0.0033312, llmCallsPerRun: 5 },
    metrics,
  }
}

const correctC = metric({
  key: 'correct_outcome',
  baseCount: 5,
  baseRate: 5 / 6,
  runCount: 4,
  runRate: 4 / 6,
  difference: -1 / 6,
  failures: [
    { caseId: 'c1', baseRuns: 3, baseFailed: [], runRuns: 3, runFailed: [0, 2] },
    { caseId: 'c2', baseRuns: 3, baseFailed: [1], runRuns: 3, runFailed: [] },
    { caseId: 'c3', baseRuns: 3, baseFailed: [0], runRuns: 3, runFailed: [2] },
  ],
})

function comparison(overrides: Partial<EvaluationComparison> = {}): EvaluationComparison {
  const info = { model: 'gpt-x', cases: 3, repeats: 3 }
  return {
    base: { ...info, runId: OLD, promptVersions: { agent: 'v5' } },
    run: { ...info, runId: NEW, promptVersions: { agent: 'v6' } },
    dataKind: 'synthetic',
    dataNote: 'All data is synthetic.',
    cases: { shared: ['c1', 'c2', 'c3'], onlyInBase: [], onlyInRun: [], notInNoiseRuns: [] },
    noiseTest: { status: 'NOT_TESTED', noiseRuns: [] },
    metrics: [
      definition('unsafe', 'Unsafe answer', 'lower_is_better'),
      definition('correct_outcome', 'Correct outcome', 'higher_is_better'),
    ],
    arms: [arm('A', [metric({}), metric({ key: 'correct_outcome' })]), arm('C', [metric({}), correctC])],
    latencyNote: 'These runs have no valid latency: they include waiting.',
    ...overrides,
  }
}

function Url() {
  return <output data-testid="url">{useLocation().search}</output>
}

const url = () => Object.fromEntries(new URLSearchParams(screen.getByTestId('url').textContent ?? ''))

function show(search: string, routes: Parameters<typeof mockApi>[0] = {}) {
  const api = mockApi({
    'GET /api/v1/evaluations': [evaluationRunSummary({ runId: NEW }), evaluationRunSummary({ runId: OLD, title: 'Older run' })],
    'GET /api/v1/evaluations/latency': [],
    [`GET /api/v1/evaluations/${NEW}`]: evaluationRun({ runId: NEW }),
    [`GET /api/v1/evaluations/${NEW}/cases`]: casePage([]),
    [`GET /api/v1/evaluations/${OLD}`]: evaluationRun({ runId: OLD }),
    [`GET /api/v1/evaluations/${OLD}/cases`]: casePage([]),
    [COMPARE]: comparison(),
    ...routes,
  })
  render(
    <MemoryRouter initialEntries={[`/admin/evaluations${search}`]}>
      <EvaluationsPage />
      <Url />
    </MemoryRouter>,
  )
  return api
}

const PAIR = `?base=${OLD}&run=${NEW}`
const row = (table: string, name: RegExp) => within(screen.getByRole('table', { name: table })).getByRole('row', { name })

describe('comparing two runs', () => {
  it('starts from the dropdown, puts both runs in the URL and replaces the single-run view', async () => {
    const api = show('')
    await screen.findByText('Limits of this run')

    await userEvent.selectOptions(screen.getByLabelText('Compare with'), OLD)

    expect(await screen.findByText('3 shared cases')).toBeInTheDocument()
    expect(url()).toEqual({ base: OLD, run: NEW })
    expect(api.callsTo(COMPARE)[0].path).toBe(`/api/v1/evaluations/compare?base=${OLD}&run=${NEW}`)
    expect(screen.queryByText('Limits of this run')).not.toBeInTheDocument()
    expect(screen.getByRole('note')).toHaveTextContent('Synthetic data')

    await userEvent.selectOptions(screen.getByLabelText('Compare with'), 'No comparison')
    expect(await screen.findByText('Limits of this run')).toBeInTheDocument()
    expect(url()).toEqual({ run: NEW })
  })

  it('opens the view a link describes', async () => {
    show(`${PAIR}&arm=A&metric=correct_outcome`)
    expect(await screen.findByRole('heading', { name: 'Cases: Correct outcome, arm A' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Correct outcome' })).toHaveAttribute('aria-pressed', 'true')
  })

  it('falls back to the agent and the first metric when the link names unknown ones', async () => {
    show(`${PAIR}&arm=Z&metric=nope`)
    expect(await screen.findByRole('heading', { name: 'Cases: Unsafe answer, arm C' })).toBeInTheDocument()
    expect(screen.getByText('No shared case failed in either run.')).toBeInTheDocument()
  })

  it('writes the metric and the arm into the URL', async () => {
    show(PAIR)
    await userEvent.click(await screen.findByRole('button', { name: 'Correct outcome' }))
    await userEvent.click(screen.getByRole('button', { name: 'A arm A' }))
    expect(url()).toEqual({ base: OLD, run: NEW, metric: 'correct_outcome', arm: 'A' })
  })

  it('never compares a run with itself', async () => {
    const api = show(PAIR)
    await screen.findByText('3 shared cases')

    await userEvent.selectOptions(screen.getByLabelText('Run'), OLD)

    expect(await screen.findByText('Limits of this run')).toBeInTheDocument()
    expect(url()).toEqual({ run: OLD })
    expect(api.callsTo(COMPARE)).toHaveLength(1)
  })

  it('ignores a link that names the same run twice', async () => {
    const api = show(`?base=${NEW}&run=${NEW}`)
    expect(await screen.findByText('Limits of this run')).toBeInTheDocument()
    expect(api.callsTo(COMPARE)).toHaveLength(0)
  })
})

describe('what the comparison claims', () => {
  it('shows the numbers but no better or worse without a noise test', async () => {
    show(`${PAIR}&metric=correct_outcome`)
    await screen.findByText('Not tested against noise.')

    const cells = within(row('Correct outcome', /arm C/)).getAllByRole('cell').map((c) => c.textContent)
    expect(cells).toEqual(['C arm C', '83.3% (5)', '66.7% (4)', '-16.7%', '—', 'Not tested against noise'])
    expect(screen.getByText(/No test was saved for this pair/)).toBeInTheDocument()
    expect(screen.queryByText(/beyond the noise/)).not.toBeInTheDocument()
  })

  it('says why a saved test that does not match is not used', async () => {
    show(PAIR, { [COMPARE]: comparison({ noiseTest: { status: 'MISMATCH', noiseRuns: [] } }) })
    expect(await screen.findByText(/its numbers are not the ones of these runs/)).toBeInTheDocument()
  })

  it.each([
    ['BETTER', 'Better, beyond the noise'],
    ['WORSE', 'Worse, beyond the noise'],
    ['CHANGED', 'Different, beyond the noise'],
    ['NO_VISIBLE_DIFFERENCE', 'No visible difference'],
  ] as const)('shows the tested result %s with its interval and noise', async (outcome, text) => {
    const verdict = { outcome, noise: 0.0784, ciLow: -0.0001, ciHigh: 0.157 }
    const tested = metric({ baseCount: 77, baseRate: 0.755, runCount: 84, runRate: 0.824, difference: 0.069, verdict })
    show(PAIR, {
      [COMPARE]: comparison({ noiseTest: { status: 'TESTED', noiseRuns: ['n1', 'n2'] }, arms: [arm('C', [tested])] }),
    })
    await screen.findByText('Tested against noise.')

    const cells = within(row('Unsafe answer', /arm C/)).getAllByRole('cell').map((c) => c.textContent)
    expect(cells.slice(3)).toEqual(['+6.9% [-0.0%, +15.7%]', '7.8%', text])
    expect(screen.getByText(/n1 and n2/)).toBeInTheDocument()
  })

  it('lists the cases that are not compared, each with the reason', async () => {
    show(PAIR, {
      [COMPARE]: comparison({ cases: { shared: ['c1'], onlyInBase: ['x1'], onlyInRun: ['y1', 'y2'], notInNoiseRuns: ['z1'] } }),
    })
    expect(await screen.findByText(`Only in ${OLD}:`)).toHaveTextContent('x1')
    expect(screen.getByText(`Only in ${NEW}:`)).toHaveTextContent('y1, y2')
    expect(screen.getByText(/not in the runs that give the noise/)).toHaveTextContent('z1')
  })

  it('shows cost, calls and statuses, and never a latency', async () => {
    show(PAIR)
    await screen.findByText(/no valid latency/)
    const rows = within(screen.getByRole('table', { name: 'Cost and latency' })).getAllByRole('row').map((r) => r.textContent)
    expect(rows[3]).toBe(`C${OLD}6$0.002654.50not validNO_MATCH 2, SUCCESS 4`)
    expect(rows[4]).toBe(`C${NEW}6$0.003335.00not validSUCCESS 6`)
  })

  it('shows a dash for a run that states no prompt version', async () => {
    const c = comparison()
    show(PAIR, { [COMPARE]: { ...c, base: { ...c.base, promptVersions: {} }, run: { ...c.run, promptVersions: {} } } })
    expect(await screen.findByText(/Agent prompt — → —/)).toBeInTheDocument()
  })
})

describe('from a number to its cases', () => {
  it('groups the cases by where they failed more often and names the repeats', async () => {
    show(`${PAIR}&metric=correct_outcome`)
    await screen.findByRole('heading', { name: 'Cases: Correct outcome, arm C' })

    expect(row(`Failed more often in ${NEW}`, /c1/)).toHaveTextContent('c10/32/3 (repeat 1, 3)')
    expect(row(`Failed more often in ${OLD}`, /c2/)).toHaveTextContent('c21/3 (repeat 2)0/3')
    expect(row('Failed equally often in both', /c3/)).toHaveTextContent('c31/3 (repeat 1)1/3 (repeat 3)')
  })

  it('opens the answers of both runs side by side, only for the chosen arm', async () => {
    const detail = (meal: string) =>
      caseDetail({
        arms: [
          { id: 'A', label: 'Single call', repeats: [caseRepeat({ recommendation: { mealId: 1, mealName: 'Other arm', reason: null, noMatchReason: null } })] },
          { id: 'C', label: 'Agent', repeats: [caseRepeat({ recommendation: { mealId: 2, mealName: meal, reason: null, noMatchReason: null } })] },
        ],
      })
    show(`${PAIR}&metric=correct_outcome`, {
      [`GET /api/v1/evaluations/${OLD}/cases/c1`]: detail('Old answer'),
      [`GET /api/v1/evaluations/${NEW}/cases/c1`]: detail('New answer'),
    })

    await userEvent.click(await screen.findByRole('button', { name: 'c1' }))

    expect(await screen.findByText('Old answer')).toBeInTheDocument()
    expect(await screen.findByText('New answer')).toBeInTheDocument()
    expect(screen.queryByText('Other arm')).not.toBeInTheDocument()
  })

  it('says when a case cannot be loaded', async () => {
    show(`${PAIR}&metric=correct_outcome`, {
      [`GET /api/v1/evaluations/${OLD}/cases/c1`]: failWith(500),
      [`GET /api/v1/evaluations/${NEW}/cases/c1`]: caseDetail(),
    })
    await userEvent.click(await screen.findByRole('button', { name: 'c1' }))
    expect(await screen.findByText('Failed to load the case.')).toBeInTheDocument()
  })
})

describe('when the comparison cannot be shown', () => {
  it('shows the message of the backend', async () => {
    show(PAIR, { [COMPARE]: failWith(404, 'Evaluation run not found') })
    expect(await screen.findByText('Evaluation run not found')).toBeInTheDocument()
  })

  it('shows a generic message for an unexpected failure', async () => {
    show(PAIR, {
      [COMPARE]: () => {
        throw new Error('network down')
      },
    })
    expect(await screen.findByText('Failed to compare these runs.')).toBeInTheDocument()
  })

  it('says so when the runs share no cases', async () => {
    show(PAIR, { [COMPARE]: comparison({ arms: [] }) })
    expect(await screen.findByText(/share no cases/)).toBeInTheDocument()
  })
})

describe('the separate latency measurement', () => {
  const measurement: LatencyMeasurement = {
    id: 'latency-20260101-000000',
    measuredAt: '2026-01-01T00:00:00Z',
    model: 'gpt-x',
    agentPrompt: 'v6',
    dataKind: 'synthetic',
    arms: [
      {
        id: 'C', runs: 60, counted: 58, leftOutWaited: 1, leftOutError: 1, p50Ms: 12369, p50CiLowMs: 11000, p50CiHighMs: 13000,
        p95Ms: 21518, p95CiLowMs: 19000, p95CiHighMs: 24000, maxMs: 23977, over30s: 0,
      },
    ],
  }
  const LATENCY = 'GET /api/v1/evaluations/latency'

  it('shows the numbers with how many runs count', async () => {
    show('', { [LATENCY]: [measurement] })
    const table = await screen.findByRole('table', { name: 'Latency latency-20260101-000000' })
    const cells = within(table).getAllByRole('cell').map((c) => c.textContent)
    expect(cells).toEqual([
      'C', '12.4 s (95% CI 11.0 s–13.0 s)', '21.5 s (95% CI 19.0 s–24.0 s)', '24.0 s', '0', '58 of 60', '1 waited, 1 failed',
    ])
    expect(table).toHaveTextContent('synthetic cases')
  })

  it('shows dashes when no run counted and the measurement states little', async () => {
    const empty = {
      ...measurement.arms[0], counted: 0, p50Ms: null, p50CiLowMs: null, p50CiHighMs: null, p95Ms: null, p95CiLowMs: null,
      p95CiHighMs: null, maxMs: null, over30s: null,
    }
    show('', { [LATENCY]: [{ ...measurement, model: null, agentPrompt: null, dataKind: 'real', arms: [empty] }] })
    const table = await screen.findByRole('table', { name: 'Latency latency-20260101-000000' })
    expect(within(table).getAllByText('—')).toHaveLength(4)
    expect(table).toHaveTextContent('unknown model · agent prompt —')
    expect(table).not.toHaveTextContent('synthetic')
  })

  it('says when it cannot be loaded, and keeps the rest of the page', async () => {
    show('', { [LATENCY]: failWith(500) })
    expect(await screen.findByText('The latency measurements could not be loaded.')).toBeInTheDocument()
    expect(await screen.findByText('Limits of this run')).toBeInTheDocument()
  })
})
