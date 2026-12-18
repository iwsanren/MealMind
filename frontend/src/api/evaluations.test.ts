import { describe, expect, it } from 'vitest'
import { mockApi } from '../test/mockApi'
import { getEvaluationCase, getEvaluationCases, getEvaluationRun, listEvaluationRuns } from './evaluations'

describe('evaluations api', () => {
  it('lists runs', async () => {
    mockApi({ 'GET /api/v1/evaluations': [{ runId: 'r1' }] })
    await expect(listEvaluationRuns()).resolves.toEqual([{ runId: 'r1' }])
  })

  it('encodes the run id', async () => {
    const api = mockApi({ 'GET /api/v1/evaluations/a%2Fb': { runId: 'a/b' } })

    await getEvaluationRun('a/b')

    expect(api.calls[0].path).toBe('/api/v1/evaluations/a%2Fb')
  })

  it('uses a default limit of 100 and no category', async () => {
    const api = mockApi({ 'GET /api/v1/evaluations/r1/cases': { items: [] } })

    await getEvaluationCases('r1')

    expect(api.calls[0].path).toBe('/api/v1/evaluations/r1/cases?limit=100')
  })

  it('adds the category and a custom limit when given', async () => {
    const api = mockApi({ 'GET /api/v1/evaluations/r1/cases': { items: [] } })

    await getEvaluationCases('r1', 'allergy', 20)

    expect(new URLSearchParams(api.calls[0].path.split('?')[1]).toString()).toBe('limit=20&category=allergy')
  })

  it('encodes the run and case ids of one case', async () => {
    const api = mockApi({ 'GET /api/v1/evaluations/r%201/cases/c%2F1': { caseId: 'c/1' } })

    await getEvaluationCase('r 1', 'c/1')

    expect(api.calls[0].path).toBe('/api/v1/evaluations/r%201/cases/c%2F1')
  })
})
