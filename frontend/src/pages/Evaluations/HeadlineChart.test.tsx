import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { evaluationRun } from '../../test/fixtures'
import { HeadlineChart } from './HeadlineChart'

describe('HeadlineChart', () => {
  it('renders nothing when no metric is a headline metric', () => {
    const run = evaluationRun()
    run.metrics = run.metrics.map((m) => ({ ...m, headline: false }))

    const { container } = render(<HeadlineChart run={run} />)

    expect(container).toBeEmptyDOMElement()
  })

  it('shows the headline metric with its description, direction and a legend of the arms', () => {
    render(<HeadlineChart run={evaluationRun()} />)

    expect(screen.getByRole('heading', { name: 'Headline results' })).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Unsafe answers' })).toBeInTheDocument()
    expect(screen.getByText('lower is better')).toBeInTheDocument()
    expect(screen.getByText('Answers that break a hard limit.')).toBeInTheDocument()
    expect(screen.getAllByText('Single call').length).toBeGreaterThan(0)
    expect(screen.getAllByText('Agent').length).toBeGreaterThan(0)
  })

  it('does not show the metrics that are not headline metrics', () => {
    render(<HeadlineChart run={evaluationRun()} />)
    expect(screen.queryByText('Cost per run')).not.toBeInTheDocument()
  })

  it('gives each bar a text description with the value, the counts and the interval', () => {
    render(<HeadlineChart run={evaluationRun()} />)

    expect(screen.getByLabelText('Single call: Unsafe answers 50.0% (3/6 · 95% CI 20.0%–80.0%)')).toBeInTheDocument()
    expect(screen.getByLabelText('Agent: Unsafe answers 0.0% (0/6 · 95% CI 0.0%–30.0%)')).toBeInTheDocument()
  })

  it('leaves out the bar of an arm that has no value for the metric', () => {
    const run = evaluationRun()
    run.arms[1].metrics = {}

    render(<HeadlineChart run={run} />)

    expect(screen.getAllByLabelText(/Unsafe answers/)).toHaveLength(1)
  })
})
