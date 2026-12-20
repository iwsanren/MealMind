import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { Chip } from './Chip'

describe('Chip', () => {
  it('is disabled when it has no click handler', () => {
    render(<Chip label="Spicy" />)
    expect(screen.getByRole('button', { name: 'Spicy' })).toBeDisabled()
  })

  it('calls the click handler', async () => {
    const onClick = vi.fn()
    render(<Chip label="Spicy" onClick={onClick} />)

    await userEvent.click(screen.getByRole('button', { name: 'Spicy' }))

    expect(onClick).toHaveBeenCalledTimes(1)
  })
})
