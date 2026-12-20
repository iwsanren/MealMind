import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { meal } from '../test/fixtures'
import { MealCard } from './MealCard'

describe('MealCard', () => {
  it('shows an unknown price and unknown allergens as unknown, not as free or safe', () => {
    render(<MealCard meal={meal({ price: null, allergens: null })} />)

    expect(screen.getByText('Price unknown')).toBeInTheDocument()
    expect(screen.getByText('Allergens unknown')).toBeInTheDocument()
  })

  it('shows a known price, protein and calories', () => {
    render(<MealCard meal={meal({ price: 12.5, proteinG: 38, calories: 520 })} />)

    expect(screen.getByText('€12.50')).toBeInTheDocument()
    expect(screen.getByText('38 g protein')).toBeInTheDocument()
    expect(screen.getByText('520 kcal')).toBeInTheDocument()
  })

  it('hides protein and calories when they are unknown', () => {
    render(<MealCard meal={meal({ proteinG: null, calories: null })} />)

    expect(screen.queryByText(/protein/)).not.toBeInTheDocument()
    expect(screen.queryByText(/kcal/)).not.toBeInTheDocument()
  })

  it('distinguishes "no listed allergens" from a list of allergens', () => {
    const { rerender } = render(<MealCard meal={meal({ allergens: [] })} />)
    expect(screen.getByText('No listed allergens')).toBeInTheDocument()

    rerender(<MealCard meal={meal({ allergens: ['milk', 'wheat'] })} />)
    expect(screen.getByText('Contains: milk, wheat')).toBeInTheDocument()
  })

  it('shows the tags grouped by dimension and skips empty dimensions', () => {
    render(<MealCard meal={meal({ mealTime: ['Lunch'], taste: ['Spicy', 'Savory'] })} />)

    expect(screen.getByText('Meal Time')).toBeInTheDocument()
    expect(screen.getByText('Taste')).toBeInTheDocument()
    expect(screen.queryByText('Mood')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Savory' })).toBeInTheDocument()
  })

  it('says "No tags" for a meal without tags', () => {
    render(<MealCard meal={meal()} />)
    expect(screen.getByText('No tags')).toBeInTheDocument()
  })

  it('renders the actions next to the name', () => {
    render(<MealCard meal={meal({ name: 'Soup' })} actions={<button>Do it</button>} />)

    expect(screen.getByRole('heading', { name: 'Soup' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Do it' })).toBeInTheDocument()
  })
})
