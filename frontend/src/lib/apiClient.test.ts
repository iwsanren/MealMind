import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { failWith, mockApi } from '../test/mockApi'
import { ApiError, apiFetch, endSession, getToken, SIGNED_OUT_EVENT, startSession } from './apiClient'

const signedOut = vi.fn()

beforeEach(() => {
  signedOut.mockClear()
  window.addEventListener(SIGNED_OUT_EVENT, signedOut)
})
afterEach(() => window.removeEventListener(SIGNED_OUT_EVENT, signedOut))

describe('session', () => {
  it('has no token before a login', () => {
    expect(getToken()).toBeNull()
  })

  it('keeps the token for this tab only, never in localStorage', () => {
    startSession('fake-token', 5)

    expect(getToken()).toBe('fake-token')
    expect(sessionStorage.getItem('mealmind.token')).toBe('fake-token')
    expect(localStorage).toHaveLength(0)
  })

  it('removes the token and announces it when the session ends', () => {
    startSession('fake-token', 5)

    endSession()

    expect(getToken()).toBeNull()
    expect(sessionStorage).toHaveLength(0)
    expect(signedOut).toHaveBeenCalledTimes(1)
  })
})

describe('apiFetch', () => {
  it('sends the token, the user id and the JSON content type', async () => {
    const api = mockApi({ 'GET /api/thing': { ok: true } })
    startSession('fake-token', 5)

    await apiFetch('/api/thing')

    expect(api.calls[0].headers).toEqual({
      'Content-Type': 'application/json',
      Authorization: 'Bearer fake-token',
      'X-User-Id': '5',
    })
  })

  it('sends neither token nor user id without a login, after a logout, or for an anonymous request', async () => {
    const api = mockApi({ 'GET /api/thing': {} })

    await apiFetch('/api/thing')
    startSession('fake-token', 5)
    await apiFetch('/api/thing', { anonymous: true })
    endSession()
    await apiFetch('/api/thing')

    expect(api.calls).toHaveLength(3)
    for (const call of api.calls) expect(call.headers).toEqual({ 'Content-Type': 'application/json' })
  })

  it('lets the caller override a header and passes the method and body on', async () => {
    const api = mockApi({ 'POST /api/thing': {} })

    await apiFetch('/api/thing', { method: 'POST', body: '{"a":1}', headers: { 'X-User-Id': '42' } })

    expect(api.calls[0]).toMatchObject({ method: 'POST', body: { a: 1 } })
    expect(api.calls[0].headers['X-User-Id']).toBe('42')
  })

  it('parses a JSON body', async () => {
    mockApi({ 'GET /api/thing': { name: 'soup', tags: ['a'] } })
    await expect(apiFetch('/api/thing')).resolves.toEqual({ name: 'soup', tags: ['a'] })
  })

  it('returns undefined for an empty body', async () => {
    mockApi({ 'DELETE /api/thing': undefined })
    await expect(apiFetch('/api/thing', { method: 'DELETE' })).resolves.toBeUndefined()
  })

  it('throws an ApiError carrying the status and the path on a non-2xx answer', async () => {
    mockApi({ 'GET /api/thing': failWith(404) })

    const error = await apiFetch('/api/thing').catch((e: unknown) => e)

    expect(error).toBeInstanceOf(ApiError)
    expect(error).toMatchObject({ status: 404, message: 'Request to /api/thing failed with status 404' })
  })

  it("keeps the backend's own explanation next to the technical message", async () => {
    mockApi({ 'GET /api/thing': failWith(409, 'This email is already registered') })

    await expect(apiFetch('/api/thing')).rejects.toMatchObject({
      message: 'Request to /api/thing failed with status 409',
      detail: 'This email is already registered',
    })
  })

  it.each(['', 'null', '{"message": 5}', '<html>'])('has no explanation when the error body is %j', async (body) => {
    vi.stubGlobal('fetch', async () => new Response(body, { status: 502 }))
    await expect(apiFetch('/api/thing')).rejects.toMatchObject({ status: 502, detail: null })
  })
})

describe('a 401 answer', () => {
  it('ends the session when the current token was refused', async () => {
    mockApi({ 'GET /api/thing': failWith(401) })
    startSession('expired-token', 5)

    await expect(apiFetch('/api/thing')).rejects.toMatchObject({ status: 401 })

    expect(getToken()).toBeNull()
    expect(signedOut).toHaveBeenCalledTimes(1)
  })

  it('leaves the session alone for other errors and for anonymous requests', async () => {
    mockApi({ 'GET /api/broken': failWith(500), 'POST /api/login': failWith(401) })
    startSession('fake-token', 5)

    await expect(apiFetch('/api/broken')).rejects.toThrow()
    await expect(apiFetch('/api/login', { method: 'POST', anonymous: true })).rejects.toThrow()

    expect(getToken()).toBe('fake-token')
    expect(signedOut).not.toHaveBeenCalled()
  })

  it('does not end a newer session when it answers a request of the old one', async () => {
    mockApi({
      'GET /api/slow': () => {
        startSession('new-token', 6) // somebody logged in while the old request was on its way
        return failWith(401)
      },
    })
    startSession('old-token', 5)

    await expect(apiFetch('/api/slow')).rejects.toThrow()

    expect(getToken()).toBe('new-token')
    expect(signedOut).not.toHaveBeenCalled()
  })
})
