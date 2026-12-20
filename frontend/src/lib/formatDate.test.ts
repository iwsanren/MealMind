import { describe, expect, it } from 'vitest'
import { formatTraceDateTime, toDateTimeInputValue, toLocalDateTimeParam } from './formatDate'

// formatTraceDateTime prints in the machine's locale, so the tests compare with the same Date, not a fixed text.
describe('formatTraceDateTime', () => {
  it('shows a dash for null and undefined', () => {
    expect(formatTraceDateTime(null)).toBe('—')
    expect(formatTraceDateTime(undefined)).toBe('—')
  })

  it('formats an ISO string', () => {
    expect(formatTraceDateTime('2026-03-04T05:06:07')).toBe(new Date('2026-03-04T05:06:07').toLocaleString())
  })

  it('formats a [year, month, day, hour, minute, second] array as local time', () => {
    expect(formatTraceDateTime([2026, 3, 4, 5, 6, 7])).toBe(new Date(2026, 2, 4, 5, 6, 7).toLocaleString())
  })

  it('fills missing array parts with defaults', () => {
    expect(formatTraceDateTime([2026])).toBe(new Date(2026, 0, 1, 0, 0, 0).toLocaleString())
  })

  it('returns the raw text for an unparseable string', () => {
    expect(formatTraceDateTime('not a date')).toBe('not a date')
  })

  it('returns the array as JSON when it makes no valid date', () => {
    expect(formatTraceDateTime([Number.NaN, 1])).toBe('[null,1]')
  })
})

describe('date parameters', () => {
  const date = new Date(2026, 0, 2, 3, 4, 59)

  it('builds the backend parameter with zero padding and no seconds', () => {
    expect(toLocalDateTimeParam(date)).toBe('2026-01-02T03:04:00')
  })

  it('builds the datetime-local input value', () => {
    expect(toDateTimeInputValue(date)).toBe('2026-01-02T03:04')
  })
})
