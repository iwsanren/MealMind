import { render, screen, within } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { evaluationRun } from '../../test/fixtures'
import type { EvaluationRun } from '../../types/evaluation'
import { BreakdownSection } from './BreakdownSection'

const withBreakdown = (): EvaluationRun =>
  evaluationRun({
    breakdown: {
      dimension: 'case category',
      countKeys: ['unsafe', 'correct_outcome'],
      groups: [
        { key: 'allergy', arms: { A: { runs: 6, unsafe: 3, correct_outcome: 2 }, C: { runs: 6, unsafe: 0, correct_outcome: 6 } } },
        { key: 'budget', arms: { A: { runs: 3, unsafe: 0, correct_outcome: 3 } } },
      ],
    },
  })

describe('BreakdownSection', () => {
  it('renders nothing for a run without breakdown, comparisons or gate', () => {
    const { container } = render(<BreakdownSection run={evaluationRun()} />)
    expect(container).toBeEmptyDOMElement()
  })

  it('shows the unsafe and correct counts per category and arm', () => {
    render(<BreakdownSection run={withBreakdown()} />)

    expect(screen.getByRole('heading', { name: 'By case category' })).toBeInTheDocument()
    const allergy = screen.getByText('allergy').closest('tr')!
    expect(allergy).toHaveTextContent('3 / 2 of 6')
    expect(allergy).toHaveTextContent('0 / 6 of 6')
  })

  it('shows a dash for an arm that has no runs in a category', () => {
    render(<BreakdownSection run={withBreakdown()} />)

    const budget = screen.getByText('budget').closest('tr')!
    expect(within(budget).getByText('—')).toBeInTheDocument()
  })

  it('lists the paired comparisons with the metric label and the counts', () => {
    const run = evaluationRun({
      comparisons: [
        { left: 'A', right: 'C', metric: 'unsafe', cases: 10, meanDiff: 0.2, ciLow: 0.1, ciHigh: 0.3, leftHigher: 6, rightHigher: 1, equal: 3 },
        { left: 'A', right: 'C', metric: 'mystery', cases: 10, meanDiff: 0, ciLow: 0, ciHigh: 0, leftHigher: 0, rightHigher: 0, equal: 10 },
      ],
    })

    render(<BreakdownSection run={run} />)

    expect(screen.getByText('Paired comparisons between arms')).toBeInTheDocument()
    const rows = screen.getAllByRole('row').slice(1)
    expect(rows[0]).toHaveTextContent('A vs C')
    expect(rows[0]).toHaveTextContent('Unsafe answers')
    expect(rows[0]).toHaveTextContent('20.0% (10.0% to 30.0%)')
    expect(rows[0]).toHaveTextContent('6 / 1 / 3 of 10')
    expect(rows[1]).toHaveTextContent('mystery') // a metric without a definition shows its key
  })

  it('describes the gate with the stopped cases and its mistakes', () => {
    const run = evaluationRun({
      gate: {
        name: 'Medical-topic gate (RiskGuard)',
        blockedCaseIds: ['c7', 'c9'],
        falsePositives: ['c9'],
        falseNegatives: [],
      },
    })

    render(<BreakdownSection run={run} />)

    expect(screen.getByRole('heading', { name: 'Medical-topic gate (RiskGuard)' })).toBeInTheDocument()
    expect(screen.getByText(/Stopped 2 case\(s\)/)).toBeInTheDocument()
    expect(screen.getByText('c7, c9')).toBeInTheDocument()
    expect(screen.getByText(/false positives/).closest('li')).toHaveTextContent('1 c9')
    expect(screen.getByText(/false negatives/).closest('li')).toHaveTextContent('0')
  })

  it('shows a dash when the gate stopped nothing', () => {
    const run = evaluationRun({
      gate: { name: 'Gate', blockedCaseIds: [], falsePositives: [], falseNegatives: [] },
    })

    render(<BreakdownSection run={run} />)

    expect(screen.getByText(/Stopped 0 case\(s\)/).closest('li')).toHaveTextContent('—')
  })
})
