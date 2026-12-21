import { beforeEach, describe, expect, it, vi } from 'vitest'
import { failWith, mockApi } from '../test/mockApi'

// session.ts keeps a module-level in-flight promise and registers a window listener when it is imported, so each
// test loads a fresh copy of the module.
async function loadSessionModule() {
  vi.resetModules()
  return import('./session')
}

beforeEach(() => {
  sessionStorage.clear()
})

describe('getOrCreateSessionId', () => {
  it('returns the cached session id without calling the API', async () => {
    sessionStorage.setItem('mealmind.sessionId', 'sess_cached')
    const api = mockApi({})
    const { getOrCreateSessionId } = await loadSessionModule()

    await expect(getOrCreateSessionId()).resolves.toBe('sess_cached')
    expect(api.calls).toHaveLength(0)
  })

  it('creates and caches a session when none is stored', async () => {
    const api = mockApi({ 'POST /api/v1/sessions': { sessionId: 'sess_new' } })
    const { getOrCreateSessionId } = await loadSessionModule()

    await expect(getOrCreateSessionId()).resolves.toBe('sess_new')

    expect(sessionStorage.getItem('mealmind.sessionId')).toBe('sess_new')
    expect(api.callsTo('POST /api/v1/sessions')).toHaveLength(1)
  })

  it('shares one request between concurrent callers', async () => {
    const api = mockApi({ 'POST /api/v1/sessions': { sessionId: 'sess_one' } }, { delayMs: 10 })
    const { getOrCreateSessionId } = await loadSessionModule()

    const ids = await Promise.all([getOrCreateSessionId(), getOrCreateSessionId(), getOrCreateSessionId()])

    expect(ids).toEqual(['sess_one', 'sess_one', 'sess_one'])
    expect(api.callsTo('POST /api/v1/sessions')).toHaveLength(1)
  })

  it('does not cache a failed creation and lets the next call retry', async () => {
    let attempt = 0
    const api = mockApi({
      'POST /api/v1/sessions': () => (++attempt === 1 ? failWith(500) : { sessionId: 'sess_retry' }),
    })
    const { getOrCreateSessionId } = await loadSessionModule()

    await expect(getOrCreateSessionId()).rejects.toThrow('failed with status 500')
    expect(sessionStorage.getItem('mealmind.sessionId')).toBeNull()

    await expect(getOrCreateSessionId()).resolves.toBe('sess_retry')
    expect(api.callsTo('POST /api/v1/sessions')).toHaveLength(2)
  })

  it('forgets the cached session when the user signs out', async () => {
    sessionStorage.setItem('mealmind.sessionId', 'sess_old')
    const { getOrCreateSessionId } = await loadSessionModule()
    const { endSession } = await import('./apiClient')

    endSession()

    expect(sessionStorage.getItem('mealmind.sessionId')).toBeNull()
    mockApi({ 'POST /api/v1/sessions': { sessionId: 'sess_for_user_2' } })
    await expect(getOrCreateSessionId()).resolves.toBe('sess_for_user_2')
  })
})
