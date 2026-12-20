import { describe, expect, it } from 'vitest'
import { mockApi } from '../test/mockApi'
import { getTraceById, getTracesBySession, getTracesByTimeRange, labelTrace } from './trace'

describe('trace api', () => {
  it('encodes the trace id', async () => {
    const api = mockApi({ 'GET /api/v1/debug/traces/a%2Fb': { traceId: 'a/b' } })

    await getTraceById('a/b')

    expect(api.calls[0].path).toBe('/api/v1/debug/traces/a%2Fb')
  })

  it('omits the limit when it is not given', async () => {
    const api = mockApi({ 'GET /api/v1/debug/sessions/s1/traces': [] })

    await getTracesBySession('s1')

    expect(api.calls[0].path).toBe('/api/v1/debug/sessions/s1/traces')
  })

  it('sends the limit when it is given', async () => {
    const api = mockApi({ 'GET /api/v1/debug/sessions/s1/traces': [] })

    await getTracesBySession('s1', 25)

    expect(api.calls[0].path).toBe('/api/v1/debug/sessions/s1/traces?limit=25')
  })

  it('sends the time range and adds onlyUnlabeled and limit only when set', async () => {
    const api = mockApi({ 'GET /api/v1/debug/traces': [] })
    const range = { startAt: '2026-01-01T00:00:00', endAt: '2026-01-02T00:00:00' }

    await getTracesByTimeRange(range)
    await getTracesByTimeRange({ ...range, onlyUnlabeled: false })
    await getTracesByTimeRange({ ...range, onlyUnlabeled: true, limit: 10 })

    const queries = api.calls.map((c) => new URLSearchParams(c.path.split('?')[1]))
    expect(queries[0].get('startAt')).toBe('2026-01-01T00:00:00')
    expect(queries[0].has('onlyUnlabeled')).toBe(false)
    expect(queries[1].has('onlyUnlabeled')).toBe(false)
    expect(queries[2].get('onlyUnlabeled')).toBe('true')
    expect(queries[2].get('limit')).toBe('10')
  })

  it('sends the label with PUT', async () => {
    const api = mockApi({ 'PUT /api/v1/debug/traces/t1/label': undefined })
    const label = { expectedIntent: 'RECOMMEND', expectedSlots: null, expectedClarifyAction: null, labelNote: 'ok' }

    await labelTrace('t1', label)

    expect(api.calls[0]).toMatchObject({ method: 'PUT', body: label })
  })
})
