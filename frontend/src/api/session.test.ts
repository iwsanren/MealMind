import { describe, expect, it } from 'vitest'
import { mockApi } from '../test/mockApi'
import { answerQuestion, createSession, recommend } from './session'

describe('session api', () => {
  it('creates a session without a source mode', async () => {
    const api = mockApi({ 'POST /api/v1/sessions': { sessionId: 'sess_1' } })

    await expect(createSession()).resolves.toEqual({ sessionId: 'sess_1' })
    expect(api.calls[0]).toMatchObject({ method: 'POST', path: '/api/v1/sessions' })
  })

  it('passes the source mode as a query parameter', async () => {
    const api = mockApi({ 'POST /api/v1/sessions': { sessionId: 'sess_1' } })

    await createSession('PERSONAL')

    expect(api.calls[0].path).toBe('/api/v1/sessions?sourceMode=PERSONAL')
  })

  it('posts the message to the encoded session id', async () => {
    const reply = { sessionId: 'a/b', source: 'RULES', fallbackReason: null, text: 'Try soup', meals: [], traceId: null }
    const api = mockApi({ 'POST /api/v1/sessions/a%2Fb/recommend': reply })

    await expect(recommend('a/b', 'something light')).resolves.toEqual(reply)
    expect(api.calls[0]).toMatchObject({ method: 'POST', body: { message: 'something light' } })
  })

  it('posts the answer to a question to the encoded session id', async () => {
    const api = mockApi({ 'POST /api/v1/sessions/a%2Fb/recommend/resume': { text: 'ok' } })
    const answer = { threadId: 'run_1', decision: 'raise_budget', maxPrice: 7 } as const

    await answerQuestion('a/b', answer)

    expect(api.calls[0]).toMatchObject({ method: 'POST', body: answer })
  })
})
