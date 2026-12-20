import { describe, expect, it } from 'vitest'
import { meal, SLOT_OPTIONS } from '../test/fixtures'
import { mockApi } from '../test/mockApi'
import type { MealRequest } from '../types/meal'
import {
  createPersonalMeal,
  deletePersonalMeal,
  getPersonalMeals,
  getPublicMeals,
  getSlotOptions,
  updatePersonalMeal,
} from './meals'

const payload: MealRequest = {
  name: 'Soup',
  mealTime: ['Lunch'],
  mood: [],
  scene: [],
  healthGoal: [],
  cuisine: [],
  taste: [],
  convenience: [],
  price: null,
  proteinG: null,
  calories: null,
  allergens: null,
}

describe('meals api', () => {
  it('lists public and personal meals', async () => {
    mockApi({
      'GET /api/v1/meals/public': [meal({ id: 1 })],
      'GET /api/v1/meals/personal': [meal({ id: 2 }), meal({ id: 3 })],
    })

    expect((await getPublicMeals()).map((m) => m.id)).toEqual([1])
    expect((await getPersonalMeals()).map((m) => m.id)).toEqual([2, 3])
  })

  it('creates a personal meal with POST and the payload', async () => {
    const api = mockApi({ 'POST /api/v1/meals/personal': meal({ id: 9, name: 'Soup' }) })

    const created = await createPersonalMeal(payload)

    expect(created.id).toBe(9)
    expect(api.calls[0]).toMatchObject({ method: 'POST', body: payload })
  })

  it('updates a meal with PUT on its id', async () => {
    const api = mockApi({ 'PUT /api/v1/meals/personal/7': meal({ id: 7 }) })

    await updatePersonalMeal(7, payload)

    expect(api.calls[0]).toMatchObject({ method: 'PUT', path: '/api/v1/meals/personal/7', body: payload })
  })

  it('deletes a meal and resolves with nothing', async () => {
    const api = mockApi({ 'DELETE /api/v1/meals/personal/7': undefined })

    await expect(deletePersonalMeal(7)).resolves.toBeUndefined()
    expect(api.calls[0].method).toBe('DELETE')
  })

  it('loads the slot options', async () => {
    mockApi({ 'GET /api/v1/slot-options': SLOT_OPTIONS })
    await expect(getSlotOptions()).resolves.toEqual(SLOT_OPTIONS)
  })
})
