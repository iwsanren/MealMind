import { act, renderHook } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import { setUserId } from './apiClient'
import { useUserId } from './useUserId'

describe('useUserId', () => {
  it('returns the stored user id', () => {
    localStorage.setItem('mealmind.userId', '8')
    const { result } = renderHook(() => useUserId())
    expect(result.current).toBe('8')
  })

  it('updates when the user id changes', () => {
    const { result } = renderHook(() => useUserId())
    expect(result.current).toBe('1')

    act(() => {
      setUserId('12')
    })

    expect(result.current).toBe('12')
  })

  it('stops listening after unmount', () => {
    const remove = vi.spyOn(window, 'removeEventListener')
    const { unmount } = renderHook(() => useUserId())

    unmount()

    expect(remove).toHaveBeenCalledWith('mealmind:userid-changed', expect.any(Function))
  })
})
