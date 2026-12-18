import { describe, expect, it, vi } from 'vitest'
import { failWith, mockApi } from '../test/mockApi'
import { ApiError, apiFetch, getUserId, setUserId, USER_ID_CHANGE_EVENT } from './apiClient'

describe('user id', () => {
  it('defaults the user id to 1 when nothing is stored', () => {
    expect(getUserId()).toBe('1')
  })

  it('stores the trimmed user id and returns it', () => {
    expect(setUserId('  7 ')).toBe('7')
    expect(getUserId()).toBe('7')
  })

  it('falls back to 1 for a blank user id', () => {
    setUserId('9')
    expect(setUserId('   ')).toBe('1')
    expect(getUserId()).toBe('1')
  })

  it('announces a user id change with the change event', () => {
    const listener = vi.fn()
    window.addEventListener(USER_ID_CHANGE_EVENT, listener)
    setUserId('3')
    window.removeEventListener(USER_ID_CHANGE_EVENT, listener)
    expect(listener).toHaveBeenCalledTimes(1)
  })
})

describe('apiFetch', () => {
  it('sends the user id and the JSON content type', async () => {
    const api = mockApi({ 'GET /api/thing': { ok: true } })
    setUserId('5')

    await apiFetch('/api/thing')

    expect(api.calls[0].headers).toMatchObject({ 'Content-Type': 'application/json', 'X-User-Id': '5' })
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
})
