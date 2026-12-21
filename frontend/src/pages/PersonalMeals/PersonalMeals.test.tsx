import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { SignedIn } from '../../test/auth'
import { meal, SLOT_OPTIONS } from '../../test/fixtures'
import { failWith, mockApi } from '../../test/mockApi'
import { enabledButton } from '../../test/queries'
import type { MealResponse } from '../../types/meal'
import PersonalMealsPage from './index'

const soup = meal({
  id: 5,
  sourceType: 'PERSONAL',
  name: 'Tomato soup',
  mealTime: ['Lunch'],
  price: 6.5,
  proteinG: 12,
  calories: 300,
  allergens: ['milk'],
})
const salad = meal({ id: 6, sourceType: 'PERSONAL', name: 'Green salad', mealTime: ['Dinner'], allergens: null })

/** A personal library that behaves like the backend: create, update and delete change what the next GET returns. */
function libraryApi(initial: MealResponse[]) {
  let meals = [...initial]
  const api = mockApi({
    'GET /api/v1/slot-options': SLOT_OPTIONS,
    'GET /api/v1/meals/personal': () => meals,
    'POST /api/v1/meals/personal': (call) => {
      const created = meal({ id: 100, sourceType: 'PERSONAL', ...(call.body as object) })
      meals = [...meals, created]
      return created
    },
    'PUT /api/v1/meals/personal/5': (call) => {
      meals = meals.map((m) => (m.id === 5 ? { ...m, ...(call.body as object) } : m))
      return meals.find((m) => m.id === 5)
    },
    'DELETE /api/v1/meals/personal/5': () => {
      meals = meals.filter((m) => m.id !== 5)
      return undefined
    },
  })
  return api
}

const nameField = () => screen.getByLabelText('Name')
const createButton = () => screen.getByRole('button', { name: 'Create meal' })

async function renderPage() {
  render(<PersonalMealsPage />, { wrapper: SignedIn })
  await screen.findByRole('heading', { name: 'My Meals' })
}

describe('PersonalMealsPage: list', () => {
  it('lists the meals with edit and delete buttons', async () => {
    libraryApi([soup, salad])
    await renderPage()

    expect(screen.getByRole('heading', { name: 'Tomato soup' })).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Green salad' })).toBeInTheDocument()
    expect(screen.getAllByRole('button', { name: 'Edit' })).toHaveLength(2)
    expect(screen.getAllByRole('button', { name: 'Delete' })).toHaveLength(2)
  })

  it('shows the empty state when there are no meals', async () => {
    libraryApi([])
    await renderPage()
    expect(screen.getByText(/No personal meals yet/)).toBeInTheDocument()
  })

  it('shows the load error and no form', async () => {
    mockApi({ 'GET /api/v1/slot-options': failWith(500), 'GET /api/v1/meals/personal': [] })
    render(<PersonalMealsPage />, { wrapper: SignedIn })

    expect(await screen.findByText(/failed with status 500/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Create meal' })).not.toBeInTheDocument()
  })

  it('shows a generic message when loading fails unexpectedly', async () => {
    mockApi({
      'GET /api/v1/slot-options': () => {
        throw new Error('network down')
      },
      'GET /api/v1/meals/personal': [],
    })
    render(<PersonalMealsPage />, { wrapper: SignedIn })

    expect(await screen.findByText('Failed to load personal meals.')).toBeInTheDocument()
  })
})

describe('PersonalMealsPage: creating a meal', () => {
  it('rejects a meal without a meal time and sends nothing', async () => {
    const api = libraryApi([])
    await renderPage()
    const user = userEvent.setup()

    await user.type(nameField(), 'Soup')
    await user.click(createButton())

    expect(await screen.findByText('Select at least one meal time.')).toBeInTheDocument()
    expect(api.callsTo('POST /api/v1/meals/personal')).toHaveLength(0)
  })

  it('clears the meal time error once a meal time is chosen and the form is sent', async () => {
    libraryApi([])
    await renderPage()
    const user = userEvent.setup()

    await user.type(nameField(), 'Soup')
    await user.click(createButton())
    await screen.findByText('Select at least one meal time.')
    await user.click(enabledButton('Lunch'))
    await user.click(createButton())

    await waitFor(() => expect(screen.queryByText('Select at least one meal time.')).not.toBeInTheDocument())
  })

  it('does not send a meal without a name', async () => {
    const api = libraryApi([])
    await renderPage()
    const user = userEvent.setup()

    await user.click(enabledButton('Lunch'))
    await user.click(createButton())

    expect(api.callsTo('POST /api/v1/meals/personal')).toHaveLength(0)
  })

  it('sends unknown facts as null', async () => {
    const api = libraryApi([])
    await renderPage()
    const user = userEvent.setup()

    await user.type(nameField(), 'Soup')
    await user.click(enabledButton('Lunch'))
    await user.click(createButton())

    await waitFor(() => expect(api.callsTo('POST /api/v1/meals/personal')).toHaveLength(1))
    expect(api.callsTo('POST /api/v1/meals/personal')[0].body).toEqual({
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
    })
  })

  it('sends price, protein and calories as numbers and the chosen tags', async () => {
    const api = libraryApi([])
    await renderPage()
    const user = userEvent.setup()

    await user.type(nameField(), 'Chili')
    await user.type(screen.getByLabelText(/Price/), '12.5')
    await user.type(screen.getByLabelText(/Protein/), '38.5')
    await user.type(screen.getByLabelText(/Calories/), '520')
    await user.click(enabledButton('Dinner'))
    await user.click(enabledButton('Spicy'))
    await user.click(createButton())

    await waitFor(() => expect(api.callsTo('POST /api/v1/meals/personal')).toHaveLength(1))
    expect(api.callsTo('POST /api/v1/meals/personal')[0].body).toMatchObject({
      name: 'Chili',
      mealTime: ['Dinner'],
      taste: ['Spicy'],
      price: 12.5,
      proteinG: 38.5,
      calories: 520,
    })
  })

  it('sends allergens as [] when known to be none, and as the list when some are chosen', async () => {
    const api = libraryApi([])
    await renderPage()
    const user = userEvent.setup()

    await user.type(nameField(), 'Rice')
    await user.click(enabledButton('Lunch'))
    await user.click(screen.getByLabelText(/I know this meal's allergens/))
    expect(screen.getByText(/contains none of the listed allergens/)).toBeInTheDocument()
    await user.click(createButton())
    await waitFor(() => expect(api.callsTo('POST /api/v1/meals/personal')).toHaveLength(1))

    await user.type(nameField(), 'Pasta')
    await user.click(enabledButton('Lunch'))
    await user.click(screen.getByLabelText(/I know this meal's allergens/))
    await user.click(screen.getByLabelText('wheat'))
    await user.click(screen.getByLabelText('egg'))
    await user.click(screen.getByLabelText('egg')) // chosen and unchosen again
    await user.click(createButton())
    await waitFor(() => expect(api.callsTo('POST /api/v1/meals/personal')).toHaveLength(2))

    const bodies = api.callsTo('POST /api/v1/meals/personal').map((c) => c.body)
    expect(bodies[0]).toMatchObject({ allergens: [] })
    expect(bodies[1]).toMatchObject({ allergens: ['wheat'] })
  })

  it('adds the new meal to the list and empties the form', async () => {
    libraryApi([])
    await renderPage()
    const user = userEvent.setup()

    await user.type(nameField(), 'Soup')
    await user.click(enabledButton('Lunch'))
    await user.click(createButton())

    expect(await screen.findByRole('heading', { name: 'Soup' })).toBeInTheDocument()
    expect(nameField()).toHaveValue('')
  })

  it('shows the error when saving fails and keeps what was typed', async () => {
    mockApi({
      'GET /api/v1/slot-options': SLOT_OPTIONS,
      'GET /api/v1/meals/personal': [],
      'POST /api/v1/meals/personal': failWith(400),
    })
    await renderPage()
    const user = userEvent.setup()

    await user.type(nameField(), 'Soup')
    await user.click(enabledButton('Lunch'))
    await user.click(createButton())

    expect(await screen.findByText(/failed with status 400/)).toBeInTheDocument()
    expect(nameField()).toHaveValue('Soup')
  })

  it('shows a generic message when saving fails unexpectedly', async () => {
    mockApi({
      'GET /api/v1/slot-options': SLOT_OPTIONS,
      'GET /api/v1/meals/personal': [],
      'POST /api/v1/meals/personal': () => {
        throw new Error('network down')
      },
    })
    await renderPage()
    const user = userEvent.setup()

    await user.type(nameField(), 'Soup')
    await user.click(enabledButton('Lunch'))
    await user.click(createButton())

    expect(await screen.findByText('Failed to save meal.')).toBeInTheDocument()
  })
})

describe('PersonalMealsPage: editing and deleting', () => {
  it('edit pre-fills the form from the meal', async () => {
    libraryApi([soup, salad])
    await renderPage()

    await userEvent.click(screen.getAllByRole('button', { name: 'Edit' })[0])

    expect(screen.getByRole('heading', { name: 'Edit meal' })).toBeInTheDocument()
    expect(nameField()).toHaveValue('Tomato soup')
    expect(screen.getByLabelText(/Price/)).toHaveValue(6.5)
    expect(screen.getByLabelText(/Protein/)).toHaveValue(12)
    expect(screen.getByLabelText(/Calories/)).toHaveValue(300)
    expect(screen.getByLabelText(/I know this meal's allergens/)).toBeChecked()
    expect(screen.getByLabelText('milk')).toBeChecked()
  })

  it('edit of a meal with unknown allergens leaves the allergen box unchecked', async () => {
    libraryApi([soup, salad])
    await renderPage()

    await userEvent.click(screen.getAllByRole('button', { name: 'Edit' })[1])

    expect(screen.getByLabelText(/I know this meal's allergens/)).not.toBeChecked()
  })

  it('saves an edit with PUT, refreshes the list and returns to add mode', async () => {
    const api = libraryApi([soup, salad])
    await renderPage()
    const user = userEvent.setup()

    await user.click(screen.getAllByRole('button', { name: 'Edit' })[0])
    await user.clear(nameField())
    await user.type(nameField(), 'Tomato basil soup')
    await user.click(screen.getByRole('button', { name: 'Save changes' }))

    expect(await screen.findByRole('heading', { name: 'Tomato basil soup' })).toBeInTheDocument()
    expect(api.callsTo('PUT /api/v1/meals/personal/5')[0].body).toMatchObject({
      name: 'Tomato basil soup',
      price: 6.5,
      allergens: ['milk'],
    })
    expect(screen.getByRole('heading', { name: 'Add meal' })).toBeInTheDocument()
  })

  it('cancel returns the form to add mode', async () => {
    libraryApi([soup])
    await renderPage()
    const user = userEvent.setup()

    await user.click(screen.getByRole('button', { name: 'Edit' }))
    await user.click(screen.getByRole('button', { name: 'Cancel' }))

    expect(screen.getByRole('heading', { name: 'Add meal' })).toBeInTheDocument()
    expect(nameField()).toHaveValue('')
  })

  it('delete removes the meal and refreshes the list', async () => {
    const api = libraryApi([soup, salad])
    await renderPage()

    await userEvent.click(screen.getAllByRole('button', { name: 'Delete' })[0])

    await waitFor(() => expect(screen.queryByRole('heading', { name: 'Tomato soup' })).not.toBeInTheDocument())
    expect(screen.getByRole('heading', { name: 'Green salad' })).toBeInTheDocument()
    expect(api.callsTo('DELETE /api/v1/meals/personal/5')).toHaveLength(1)
  })

  it('deleting the meal that is being edited resets the form', async () => {
    libraryApi([soup, salad])
    await renderPage()
    const user = userEvent.setup()

    await user.click(screen.getAllByRole('button', { name: 'Edit' })[0])
    await user.click(screen.getAllByRole('button', { name: 'Delete' })[0])

    await waitFor(() => expect(screen.getByRole('heading', { name: 'Add meal' })).toBeInTheDocument())
  })

  it('deleting another meal keeps the form on the meal being edited', async () => {
    mockApi({
      'GET /api/v1/slot-options': SLOT_OPTIONS,
      'GET /api/v1/meals/personal': [soup, salad],
      'DELETE /api/v1/meals/personal/6': undefined,
    })
    await renderPage()
    const user = userEvent.setup()

    await user.click(screen.getAllByRole('button', { name: 'Edit' })[0])
    await user.click(screen.getAllByRole('button', { name: 'Delete' })[1])

    await waitFor(() => expect(screen.getByRole('heading', { name: 'Edit meal' })).toBeInTheDocument())
    expect(nameField()).toHaveValue('Tomato soup')
  })

  it('shows the error when deleting fails', async () => {
    mockApi({
      'GET /api/v1/slot-options': SLOT_OPTIONS,
      'GET /api/v1/meals/personal': [soup],
      'DELETE /api/v1/meals/personal/5': failWith(404),
    })
    await renderPage()

    await userEvent.click(screen.getByRole('button', { name: 'Delete' }))

    expect(await screen.findByText(/failed with status 404/)).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Tomato soup' })).toBeInTheDocument()
  })

  it('shows a generic message when deleting fails unexpectedly', async () => {
    mockApi({
      'GET /api/v1/slot-options': SLOT_OPTIONS,
      'GET /api/v1/meals/personal': [soup],
      'DELETE /api/v1/meals/personal/5': () => {
        throw new Error('network down')
      },
    })
    await renderPage()

    await userEvent.click(screen.getByRole('button', { name: 'Delete' }))

    expect(await screen.findByText('Failed to delete meal.')).toBeInTheDocument()
  })
})
