import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { SignedIn } from '../../test/auth'
import { meal, SLOT_OPTIONS } from '../../test/fixtures'
import { failWith, mockApi } from '../../test/mockApi'
import { enabledButton } from '../../test/queries'
import PublicMealsPage from './index'

const options = { ...SLOT_OPTIONS, taste: ['Spicy', 'Mild'] }
const meals = [
  meal({ id: 1, name: 'Spicy lunch', mealTime: ['Lunch'], taste: ['Spicy'] }),
  meal({ id: 2, name: 'Mild lunch', mealTime: ['Lunch'], taste: ['Mild'] }),
  meal({ id: 3, name: 'Spicy dinner', mealTime: ['Dinner'], taste: ['Spicy'] }),
]

function showLibrary() {
  mockApi({ 'GET /api/v1/slot-options': options, 'GET /api/v1/meals/public': meals })
  render(<PublicMealsPage />, { wrapper: SignedIn })
}

const shown = () => screen.queryAllByRole('heading', { level: 3 }).map((h) => h.textContent)

describe('PublicMealsPage', () => {
  it('shows loading and then the meals', async () => {
    mockApi({ 'GET /api/v1/slot-options': options, 'GET /api/v1/meals/public': meals }, { delayMs: 20 })
    render(<PublicMealsPage />, { wrapper: SignedIn })

    expect(screen.getByText('Loading...')).toBeInTheDocument()
    expect(await screen.findByText('Spicy lunch')).toBeInTheDocument()
    expect(screen.queryByText('Loading...')).not.toBeInTheDocument()
    expect(shown()).toEqual(['Spicy lunch', 'Mild lunch', 'Spicy dinner'])
  })

  it('shows the API error message when loading fails', async () => {
    mockApi({ 'GET /api/v1/slot-options': failWith(500), 'GET /api/v1/meals/public': meals })
    render(<PublicMealsPage />, { wrapper: SignedIn })

    expect(await screen.findByText(/failed with status 500/)).toBeInTheDocument()
    expect(screen.queryByText('Spicy lunch')).not.toBeInTheDocument()
  })

  it('shows a generic message for an unexpected error', async () => {
    mockApi({
      'GET /api/v1/slot-options': () => {
        throw new Error('network down')
      },
      'GET /api/v1/meals/public': meals,
    })
    render(<PublicMealsPage />, { wrapper: SignedIn })

    expect(await screen.findByText('Failed to load meals.')).toBeInTheDocument()
  })

  it('narrows the list when a tag is selected', async () => {
    showLibrary()
    await screen.findByText('Spicy lunch')

    await userEvent.click(enabledButton('Dinner'))

    expect(shown()).toEqual(['Spicy dinner'])
  })

  it('treats two tags in one dimension as "any of"', async () => {
    showLibrary()
    await screen.findByText('Spicy lunch')
    const user = userEvent.setup()

    await user.click(enabledButton('Dinner'))
    await user.click(enabledButton('Lunch'))

    expect(shown()).toEqual(['Spicy lunch', 'Mild lunch', 'Spicy dinner'])
  })

  it('treats tags in different dimensions as "all of"', async () => {
    showLibrary()
    await screen.findByText('Spicy lunch')
    const user = userEvent.setup()

    await user.click(enabledButton('Lunch'))
    await user.click(enabledButton('Spicy'))

    expect(shown()).toEqual(['Spicy lunch'])
  })

  it('restores the list when a tag is deselected', async () => {
    showLibrary()
    await screen.findByText('Spicy lunch')
    const user = userEvent.setup()

    await user.click(enabledButton('Dinner'))
    await user.click(enabledButton('Dinner'))

    expect(shown()).toHaveLength(3)
  })

  it('shows the empty state when no meal matches', async () => {
    showLibrary()
    await screen.findByText('Spicy lunch')
    const user = userEvent.setup()

    await user.click(enabledButton('Dinner'))
    await user.click(enabledButton('Mild'))

    expect(screen.getByText('No meals match the selected filters.')).toBeInTheDocument()
  })

  it('hides a dimension that has no options', async () => {
    showLibrary()
    await screen.findByText('Spicy lunch')

    expect(screen.getByText('Cuisine')).toBeInTheDocument()
    expect(screen.queryByText('Scene')).not.toBeInTheDocument()
  })

  it('gives every meal like and dislike buttons', async () => {
    showLibrary()
    await screen.findByText('Spicy lunch')

    expect(screen.getAllByRole('button', { name: 'Like' })).toHaveLength(3)
  })
})
