import { describe, expect, it } from 'vitest'
import type { MetricDefinition, MetricValue } from '../../types/evaluation'
import { armColor, formatDate, formatDetail, formatMetric, goalHint, percent, seconds, signedPercent } from './format'

const definition = (overrides: Partial<MetricDefinition>): MetricDefinition => ({
  key: 'm',
  label: 'Metric',
  description: '',
  type: 'rate',
  unit: '%',
  goal: 'neutral',
  headline: false,
  ...overrides,
})

const value = (overrides: Partial<MetricValue>): MetricValue => ({
  k: null,
  n: null,
  value: null,
  ciLow: null,
  ciHigh: null,
  ...overrides,
})

describe('armColor', () => {
  it('gives the known arms their own colour whatever their position', () => {
    expect(armColor('A', 2)).toBe(armColor('A', 0))
    expect(new Set([armColor('A', 0), armColor('B', 0), armColor('C', 0)]).size).toBe(3)
  })

  it('falls back to a palette colour by position for an unknown arm and wraps around', () => {
    expect(armColor('X', 3)).toBe(armColor('Y', 3))
    expect(armColor('X', 8)).toBe(armColor('X', 0))
  })
})

describe('percent', () => {
  it('formats a share with one decimal by default', () => {
    expect(percent(0.3043)).toBe('30.4%')
  })

  it('takes the number of decimals', () => {
    expect(percent(0.5, 0)).toBe('50%')
  })

  it('shows a dash for a missing value', () => {
    expect(percent(null)).toBe('—')
  })
})

describe('formatMetric', () => {
  it('shows a dash when the metric or its value is missing', () => {
    expect(formatMetric(definition({}), undefined)).toBe('—')
    expect(formatMetric(definition({}), value({ value: null }))).toBe('—')
  })

  it('formats a rate as a percentage', () => {
    expect(formatMetric(definition({ type: 'rate' }), value({ value: 0.25 }))).toBe('25.0%')
  })

  it('formats a dollar mean with five decimals', () => {
    expect(formatMetric(definition({ type: 'mean', unit: 'USD' }), value({ value: 0.00248 }))).toBe('$0.00248')
  })

  it('formats another mean with its unit', () => {
    expect(formatMetric(definition({ type: 'mean', unit: 'calls' }), value({ value: 4.456 }))).toBe('4.46 calls')
  })
})

describe('formatDetail', () => {
  it('is empty for a mean or a missing metric', () => {
    expect(formatDetail(undefined)).toBe('')
    expect(formatDetail(value({ value: 1 }))).toBe('')
  })

  it('shows the counts, and the interval when there is one', () => {
    expect(formatDetail(value({ k: 31, n: 102 }))).toBe('31/102')
    expect(formatDetail(value({ k: 31, n: 102, ciLow: 0.223, ciHigh: 0.399 }))).toBe('31/102 · 95% CI 22.3%–39.9%')
  })
})

describe('goalHint', () => {
  it('says which direction is better, and nothing for a neutral metric', () => {
    expect(goalHint('lower_is_better')).toBe('lower is better')
    expect(goalHint('higher_is_better')).toBe('higher is better')
    expect(goalHint('neutral')).toBe('')
  })
})

describe('formatDate', () => {
  it('shows a dash for a missing date', () => {
    expect(formatDate(null)).toBe('—')
  })

  it('formats a valid date in the local format and keeps text that is not a date', () => {
    expect(formatDate('2026-01-02T03:04:05Z')).toBe(new Date('2026-01-02T03:04:05Z').toLocaleString())
    expect(formatDate('yesterday')).toBe('yesterday')
  })
})

describe('signedPercent', () => {
  it('always shows a sign and rounds like the comparison script', () => {
    expect(signedPercent(0.069)).toBe('+6.9%')
    expect(signedPercent(-0.157)).toBe('-15.7%')
    expect(signedPercent(0)).toBe('+0.0%')
    expect(signedPercent(-3e-17)).toBe('-0.0%') // Python prints a tiny negative number this way too
  })
})

describe('seconds', () => {
  it('turns milliseconds into seconds, or a dash when nothing was measured', () => {
    expect(seconds(12369)).toBe('12.4 s')
    expect(seconds(null)).toBe('—')
  })
})
