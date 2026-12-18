import { act, renderHook, waitFor } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { gate } from '../test/mockApi'
import { useFetched } from './useFetched'

describe('useFetched', () => {
  it('does nothing for a null request', () => {
    const { result } = renderHook(() => useFetched<string>(null))
    expect(result.current).toEqual({ status: 'idle', data: null, error: null })
  })

  it('is loading until the request answers, and then ready with the data', async () => {
    const answer = gate()
    const load = async () => {
      await answer.opened
      return 'soup'
    }
    const { result } = renderHook(() => useFetched(load))

    expect(result.current.status).toBe('loading')
    await act(async () => {
      answer.open()
    })

    await waitFor(() => expect(result.current).toEqual({ status: 'ready', data: 'soup', error: null }))
  })

  it('reports a failure with the error', async () => {
    const boom = new Error('boom')
    const load = () => Promise.reject(boom)
    const { result } = renderHook(() => useFetched(load))

    await waitFor(() => expect(result.current).toEqual({ status: 'failed', data: null, error: boom }))
  })

  it('stops returning the old result as soon as the request changes', async () => {
    const first = () => Promise.resolve('first')
    const secondAnswer = gate()
    const second = async () => {
      await secondAnswer.opened
      return 'second'
    }
    const { result, rerender } = renderHook(({ load }) => useFetched(load), { initialProps: { load: first } })
    await waitFor(() => expect(result.current.data).toBe('first'))

    rerender({ load: second })

    expect(result.current).toEqual({ status: 'loading', data: null, error: null })
    await act(async () => {
      secondAnswer.open()
    })
    await waitFor(() => expect(result.current.data).toBe('second'))
  })

  it('ignores an answer that arrives after the request changed again', async () => {
    const slowAnswer = gate()
    const slow = async () => {
      await slowAnswer.opened
      return 'slow'
    }
    const fast = () => Promise.resolve('fast')
    const { result, rerender } = renderHook(({ load }) => useFetched(load), { initialProps: { load: slow } })

    rerender({ load: fast })
    await waitFor(() => expect(result.current.data).toBe('fast'))
    await act(async () => {
      slowAnswer.open()
    })

    expect(result.current.data).toBe('fast')
  })

  it('goes back to idle when the request is set to null', async () => {
    const load = () => Promise.resolve('x')
    const { result, rerender } = renderHook(({ l }) => useFetched(l), {
      initialProps: { l: load as (() => Promise<string>) | null },
    })
    await waitFor(() => expect(result.current.status).toBe('ready'))

    rerender({ l: null })

    expect(result.current.status).toBe('idle')
  })
})
