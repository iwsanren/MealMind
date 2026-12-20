import { render, screen, within } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { evaluationRun } from '../../test/fixtures'
import { MetricsTable } from './MetricsTable'

describe('MetricsTable', () => {
  it('has one column per arm and one row per metric, plus the number of runs', () => {
    render(<MetricsTable run={evaluationRun()} />)

    const rows = screen.getAllByRole('row')
    expect(rows.map((r) => within(r).queryAllByRole('cell')[0]?.textContent)).toEqual([
      undefined,
      'Unsafe answerslower is better',
      'Cost per run',
      'Runs',
    ])
    expect(screen.getByRole('columnheader', { name: /A\s*Single call/ })).toBeInTheDocument()
    expect(screen.getByRole('columnheader', { name: /C\s*Agent/ })).toBeInTheDocument()
  })

  it('shows each value with its counts and interval, and a dash where an arm has no value', () => {
    render(<MetricsTable run={evaluationRun()} />)

    const unsafe = screen.getByText('Unsafe answers').closest('tr')!
    expect(within(unsafe).getByText('50.0%')).toBeInTheDocument()
    expect(within(unsafe).getByText('3/6 · 95% CI 20.0%–80.0%')).toBeInTheDocument()
    const cost = screen.getByText('Cost per run').closest('tr')!
    expect(within(cost).getByText('$0.00248')).toBeInTheDocument()
    expect(within(cost).getByText('—')).toBeInTheDocument()
  })

  it('shows how many runs each arm had', () => {
    render(<MetricsTable run={evaluationRun()} />)

    const runs = screen.getByText('Runs').closest('tr')!
    expect(within(runs).getAllByText('6')).toHaveLength(2)
  })
})
