import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { describe, expect, it } from 'vitest'
import { casePage, evaluationRun, evaluationRunSummary } from '../../test/fixtures'
import { failWith, mockApi } from '../../test/mockApi'
import type { EvaluationRun } from '../../types/evaluation'
import EvaluationsPage from './index'

const NEW_ID = '20260102T000000Z'
const OLD_ID = '20260101T000000Z'

const runs = [
  evaluationRunSummary({ runId: NEW_ID, title: 'Newest run' }),
  evaluationRunSummary({ runId: OLD_ID, title: 'Older run' }),
]

const newRun = evaluationRun({ runId: NEW_ID, meta: { ...evaluationRun().meta, model: 'model-new' } })
const oldRun = evaluationRun({ runId: OLD_ID, meta: { ...evaluationRun().meta, model: 'model-old' } })

function evaluationsApi(extra: Record<string, unknown> = {}, options: { delayMs?: number } = {}) {
  return mockApi(
    {
      'GET /api/v1/evaluations': runs,
      'GET /api/v1/evaluations/latency': [],
      [`GET /api/v1/evaluations/${NEW_ID}`]: newRun,
      [`GET /api/v1/evaluations/${OLD_ID}`]: oldRun,
      [`GET /api/v1/evaluations/${NEW_ID}/cases`]: casePage([]),
      [`GET /api/v1/evaluations/${OLD_ID}/cases`]: casePage([]),
      ...extra,
    },
    options,
  )
}

const runSelect = () => screen.getByLabelText('Run')

describe('EvaluationsPage', () => {
  it('shows the newest run first, with its details', async () => {
    evaluationsApi()
    render(<EvaluationsPage />, { wrapper: MemoryRouter })

    expect(screen.getByText('Loading…')).toBeInTheDocument()
    expect(await screen.findByText('model-new')).toBeInTheDocument()
    expect(runSelect()).toHaveValue(NEW_ID)
    expect(screen.getByText('v3')).toBeInTheDocument() // agent prompt version
    expect(screen.getByText('$0.1234')).toBeInTheDocument()
    expect(screen.getByText(NEW_ID, { selector: 'span.font-mono' })).toBeInTheDocument()
    expect(screen.getByText('This is one run.')).toBeInTheDocument()
  })

  it('lists every run in the dropdown with its title', async () => {
    evaluationsApi()
    render(<EvaluationsPage />, { wrapper: MemoryRouter })
    await screen.findByText('model-new')

    const options = within(runSelect()).getAllByRole('option').map((o) => o.textContent)
    expect(options[0]).toMatch(/^Newest run/)
    expect(options[1]).toMatch(/^Older run/)
  })

  it('shows no data of the old run while the chosen run loads, and then the new one', async () => {
    evaluationsApi({}, { delayMs: 40 })
    render(<EvaluationsPage />, { wrapper: MemoryRouter })
    await screen.findByText('model-new')

    await userEvent.selectOptions(runSelect(), OLD_ID)

    expect(screen.queryByText('model-new')).not.toBeInTheDocument()
    expect(await screen.findByText('model-old')).toBeInTheDocument()
    expect(runSelect()).toHaveValue(OLD_ID)
  })

  it('shows the empty-state hint when there are no runs', async () => {
    evaluationsApi({ 'GET /api/v1/evaluations': [] })
    render(<EvaluationsPage />, { wrapper: MemoryRouter })

    expect(await screen.findByText(/No evaluation runs found/)).toBeInTheDocument()
    expect(screen.queryByLabelText('Run')).not.toBeInTheDocument()
  })

  it('shows an error, not the empty hint, when the run list cannot be loaded', async () => {
    evaluationsApi({ 'GET /api/v1/evaluations': failWith(500) })
    render(<EvaluationsPage />, { wrapper: MemoryRouter })

    expect(await screen.findByText(/failed with status 500/)).toBeInTheDocument()
    expect(screen.queryByText(/No evaluation runs found/)).not.toBeInTheDocument()
    expect(screen.queryByText('Loading…')).not.toBeInTheDocument()
  })

  it('shows a generic message when the run list fails unexpectedly', async () => {
    evaluationsApi({
      'GET /api/v1/evaluations': () => {
        throw new Error('network down')
      },
    })
    render(<EvaluationsPage />, { wrapper: MemoryRouter })

    expect(await screen.findByText('Failed to load the evaluation runs.')).toBeInTheDocument()
  })

  it('shows the error of a run that cannot be loaded and keeps the dropdown', async () => {
    evaluationsApi({ [`GET /api/v1/evaluations/${NEW_ID}`]: failWith(404) })
    render(<EvaluationsPage />, { wrapper: MemoryRouter })

    expect(await screen.findByText(/failed with status 404/)).toBeInTheDocument()
    expect(runSelect()).toBeInTheDocument()
  })

  it('shows a generic message when a run fails unexpectedly', async () => {
    evaluationsApi({
      [`GET /api/v1/evaluations/${NEW_ID}`]: () => {
        throw new Error('network down')
      },
    })
    render(<EvaluationsPage />, { wrapper: MemoryRouter })

    expect(await screen.findByText('Failed to load this run.')).toBeInTheDocument()
  })

  it('drops the error once another run loads', async () => {
    evaluationsApi({ [`GET /api/v1/evaluations/${NEW_ID}`]: failWith(404) })
    render(<EvaluationsPage />, { wrapper: MemoryRouter })
    await screen.findByText(/failed with status 404/)

    await userEvent.selectOptions(runSelect(), OLD_ID)

    expect(await screen.findByText('model-old')).toBeInTheDocument()
    expect(screen.queryByText(/failed with status 404/)).not.toBeInTheDocument()
  })
})

describe('EvaluationsPage: where the data comes from', () => {
  async function showRun(run: EvaluationRun) {
    evaluationsApi({ [`GET /api/v1/evaluations/${NEW_ID}`]: run })
    render(<EvaluationsPage />, { wrapper: MemoryRouter })
    await screen.findByText('Limits of this run')
  }

  it('labels synthetic data and shows the note', async () => {
    await showRun(evaluationRun({ dataKind: 'synthetic', dataNote: 'Dishes were written for the test.' }))

    expect(screen.getByRole('note')).toHaveTextContent('Synthetic data')
    expect(screen.getByRole('note')).toHaveTextContent('Dishes were written for the test.')
  })

  it('warns when the origin of the data is not stated', async () => {
    await showRun(evaluationRun({ dataKind: 'unknown', dataNote: 'Do not read these as accuracy.' }))

    expect(screen.getByRole('note')).toHaveTextContent('Origin of the data not stated')
  })

  it('shows no banner for real data', async () => {
    await showRun(evaluationRun({ dataKind: 'real' }))

    expect(screen.queryByRole('note')).not.toBeInTheDocument()
  })

  it('shows a dash for a model, cost and prompt versions the run does not state', async () => {
    const base = evaluationRun()
    await showRun(
      evaluationRun({ meta: { ...base.meta, model: null, spentUsd: null, cases: null, repeats: null, promptVersions: {} } }),
    )

    expect(screen.getByText('Model:')).toHaveTextContent('Model: —')
    expect(screen.getByText('Spent:')).toHaveTextContent('Spent: —')
    expect(screen.queryByText(/prompt:/)).not.toBeInTheDocument()
  })

  it('hides the limits section when the run has no caveats', async () => {
    evaluationsApi({ [`GET /api/v1/evaluations/${NEW_ID}`]: evaluationRun({ caveats: [] }) })
    render(<EvaluationsPage />, { wrapper: MemoryRouter })
    await screen.findByText('Model:')

    expect(screen.queryByText('Limits of this run')).not.toBeInTheDocument()
  })
})
