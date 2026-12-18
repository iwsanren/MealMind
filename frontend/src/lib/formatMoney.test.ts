import { describe, expect, it } from 'vitest'
import { formatMoney, MEAL_CURRENCY_CODE } from './formatMoney'

describe('formatMoney', () => {
  it('formats euros with two decimals', () => {
    expect(formatMoney(12.5)).toBe('€12.50')
    expect(formatMoney(8)).toBe('€8.00')
  })

  it('formats zero as a real price, not as unknown', () => {
    expect(formatMoney(0)).toBe('€0.00')
  })

  it('shows "Price unknown" for null and undefined', () => {
    expect(formatMoney(null)).toBe('Price unknown')
    expect(formatMoney(undefined)).toBe('Price unknown')
  })

  it('uses a custom label for an unknown price when given', () => {
    expect(formatMoney(null, 'n/a')).toBe('n/a')
  })

  it('exposes the currency code for form labels', () => {
    expect(MEAL_CURRENCY_CODE).toBe('EUR')
  })
})
