import { act, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { getUserId, setUserId } from '../../lib/apiClient'
import { UserIdField } from './UserIdField'

describe('UserIdField', () => {
  it('shows the stored user id', () => {
    localStorage.setItem('mealmind.userId', '4')
    render(<UserIdField />)
    expect(screen.getByLabelText('User ID')).toHaveValue(4)
  })

  it('saves the typed id on Enter and keeps the focus in the input', async () => {
    render(<UserIdField />)
    const input = screen.getByLabelText('User ID')
    const user = userEvent.setup()

    await user.clear(input)
    await user.type(input, '7{Enter}')

    expect(getUserId()).toBe('7')
    expect(input).toHaveFocus()
    expect(input).toHaveValue(7)
  })

  it('saves the typed id when the input loses focus', async () => {
    render(<UserIdField />)
    const input = screen.getByLabelText('User ID')
    const user = userEvent.setup()

    await user.clear(input)
    await user.type(input, '9')
    await user.tab()

    expect(getUserId()).toBe('9')
  })

  it('falls back to 1 when the field is cleared and left', async () => {
    localStorage.setItem('mealmind.userId', '5')
    render(<UserIdField />)
    const input = screen.getByLabelText('User ID')
    const user = userEvent.setup()

    await user.clear(input)
    await user.tab()

    expect(getUserId()).toBe('1')
    expect(input).toHaveValue(1)
  })

  it('follows a change made somewhere else', () => {
    render(<UserIdField />)

    act(() => {
      setUserId('3')
    })

    expect(screen.getByLabelText('User ID')).toHaveValue(3)
  })
})
