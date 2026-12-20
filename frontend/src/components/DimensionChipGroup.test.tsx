import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { DimensionChipGroup } from './DimensionChipGroup'

describe('DimensionChipGroup', () => {
  it('renders nothing when the dimension has no options', () => {
    const { container } = render(
      <DimensionChipGroup dimension="mood" options={[]} selected={new Set()} onToggle={() => {}} />,
    )
    expect(container).toBeEmptyDOMElement()
  })

  it('shows the label and one chip per option', () => {
    render(<DimensionChipGroup dimension="cuisine" options={['Italian', 'Asian']} selected={new Set()} onToggle={() => {}} />)

    expect(screen.getByText('Cuisine')).toBeInTheDocument()
    expect(screen.getAllByRole('button').map((b) => b.textContent)).toEqual(['Italian', 'Asian'])
  })

  it('reports the clicked value', async () => {
    const onToggle = vi.fn()
    render(<DimensionChipGroup dimension="cuisine" options={['Italian']} selected={new Set()} onToggle={onToggle} />)

    await userEvent.click(screen.getByRole('button', { name: 'Italian' }))

    expect(onToggle).toHaveBeenCalledWith('Italian')
  })

  it('marks a required dimension with a star', () => {
    render(<DimensionChipGroup dimension="mealTime" options={['Lunch']} selected={new Set()} onToggle={() => {}} required />)
    expect(screen.getByText('*')).toBeInTheDocument()
  })

  it('shows its error message', () => {
    render(
      <DimensionChipGroup
        dimension="mealTime"
        options={['Lunch']}
        selected={new Set()}
        onToggle={() => {}}
        error="Select at least one meal time."
      />,
    )
    expect(screen.getByText('Select at least one meal time.')).toBeInTheDocument()
  })
})
