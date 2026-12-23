import { apiFetch } from '../lib/apiClient'
import type {
  CaseDetail,
  CasePage,
  EvaluationComparison,
  EvaluationRun,
  EvaluationRunSummary,
  LatencyMeasurement,
} from '../types/evaluation'

export function listEvaluationRuns(): Promise<EvaluationRunSummary[]> {
  return apiFetch<EvaluationRunSummary[]>('/api/v1/evaluations', { anonymous: true })
}

export function getEvaluationRun(runId: string): Promise<EvaluationRun> {
  return apiFetch<EvaluationRun>(`/api/v1/evaluations/${encodeURIComponent(runId)}`, {
    anonymous: true,
  })
}

export function compareEvaluationRuns(base: string, run: string): Promise<EvaluationComparison> {
  const search = new URLSearchParams({ base, run })
  return apiFetch<EvaluationComparison>(`/api/v1/evaluations/compare?${search.toString()}`, { anonymous: true })
}

export function listLatencyMeasurements(): Promise<LatencyMeasurement[]> {
  return apiFetch<LatencyMeasurement[]>('/api/v1/evaluations/latency', { anonymous: true })
}

export function getEvaluationCases(runId: string, category?: string, limit = 100): Promise<CasePage> {
  const search = new URLSearchParams({ limit: String(limit) })
  if (category) search.set('category', category)
  return apiFetch<CasePage>(`/api/v1/evaluations/${encodeURIComponent(runId)}/cases?${search.toString()}`, {
    anonymous: true,
  })
}

export function getEvaluationCase(runId: string, caseId: string): Promise<CaseDetail> {
  return apiFetch<CaseDetail>(
    `/api/v1/evaluations/${encodeURIComponent(runId)}/cases/${encodeURIComponent(caseId)}`,
    { anonymous: true },
  )
}
