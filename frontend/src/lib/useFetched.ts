import { useEffect, useState } from 'react'

type Settled<T> =
  | { source: () => Promise<T>; ok: true; data: T }
  | { source: () => Promise<T>; ok: false; error: unknown }

export type Fetched<T> =
  | { status: 'idle'; data: null; error: null }
  | { status: 'loading'; data: null; error: null }
  | { status: 'ready'; data: T; error: null }
  | { status: 'failed'; data: null; error: unknown }

/**
 * Runs `load` when it changes and returns its result. Pass null to fetch nothing.
 *
 * `load` must be stable between renders (a module-level function, or wrapped in useCallback/useMemo with the
 * values it depends on): a new function means "a different request". The result is stored together with the
 * function that produced it, and only returned while that function is still the current one. So when the inputs
 * change, the old result stops being shown on the very next render (status 'loading'), without resetting state
 * inside an effect. An answer that arrives after the inputs changed again is ignored.
 */
export function useFetched<T>(load: (() => Promise<T>) | null): Fetched<T> {
  const [settled, setSettled] = useState<Settled<T> | null>(null)

  useEffect(() => {
    if (!load) return
    let cancelled = false
    load().then(
      (data) => {
        if (!cancelled) setSettled({ source: load, ok: true, data })
      },
      (error: unknown) => {
        if (!cancelled) setSettled({ source: load, ok: false, error })
      },
    )
    return () => {
      cancelled = true
    }
  }, [load])

  if (!load) return { status: 'idle', data: null, error: null }
  if (settled?.source !== load) return { status: 'loading', data: null, error: null }
  return settled.ok
    ? { status: 'ready', data: settled.data, error: null }
    : { status: 'failed', data: null, error: settled.error }
}
