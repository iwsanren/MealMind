import { describe, expect, it } from 'vitest'
import { meal } from '../test/fixtures'
import { SLOT_DIMENSIONS, type SlotDimension } from '../types/meal'
import { filterMealsBySlots } from './mealFilters'

function selection(chosen: Partial<Record<SlotDimension, string[]>> = {}) {
  return Object.fromEntries(SLOT_DIMENSIONS.map((d) => [d, new Set(chosen[d] ?? [])])) as Record<
    SlotDimension,
    Set<string>
  >
}

const spicyLunch = meal({ id: 1, mealTime: ['Lunch'], taste: ['Spicy'] })
const mildLunch = meal({ id: 2, mealTime: ['Lunch'], taste: ['Mild'] })
const spicyDinner = meal({ id: 3, mealTime: ['Dinner'], taste: ['Spicy'] })
const untagged = meal({ id: 4 })
const ids = (meals: { id: number }[]) => meals.map((m) => m.id)

describe('filterMealsBySlots', () => {
  it('returns every meal when nothing is selected', () => {
    expect(ids(filterMealsBySlots([spicyLunch, untagged], selection()))).toEqual([1, 4])
  })

  it('keeps a meal that has any of the selected tags in one dimension', () => {
    const result = filterMealsBySlots([spicyLunch, mildLunch, spicyDinner], selection({ taste: ['Spicy', 'Sweet'] }))
    expect(ids(result)).toEqual([1, 3])
  })

  it('requires a match in every dimension that has a selection', () => {
    const result = filterMealsBySlots(
      [spicyLunch, mildLunch, spicyDinner],
      selection({ mealTime: ['Lunch'], taste: ['Spicy'] }),
    )
    expect(ids(result)).toEqual([1])
  })

  it('drops a meal with no tags in a selected dimension', () => {
    expect(filterMealsBySlots([untagged], selection({ mealTime: ['Lunch'] }))).toEqual([])
  })

  it('returns an empty list for an empty input', () => {
    expect(filterMealsBySlots([], selection({ taste: ['Spicy'] }))).toEqual([])
  })
})
