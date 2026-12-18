import { describe, expect, it } from 'vitest'
import { mockApi } from '../test/mockApi'
import { submitFeedback } from './feedback'

describe('feedback api', () => {
  it('posts the feedback payload', async () => {
    const api = mockApi({ 'POST /api/v1/feedback': undefined })
    const payload = { sessionId: 'sess_1', itemId: 4, action: 'LIKE' as const, rating: 5, reason: '' }

    await expect(submitFeedback(payload)).resolves.toBeUndefined()

    expect(api.calls[0]).toMatchObject({ method: 'POST', body: payload })
  })
})
