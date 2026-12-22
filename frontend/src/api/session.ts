import { apiFetch } from '../lib/apiClient'
import type { MealResponse } from '../types/meal'

interface CreateSessionResponse {
  sessionId: string
}

export function createSession(sourceMode?: 'PERSONAL' | 'PUBLIC'): Promise<CreateSessionResponse> {
  const query = sourceMode ? `?sourceMode=${sourceMode}` : ''
  return apiFetch<CreateSessionResponse>(`/api/v1/sessions${query}`, { method: 'POST' })
}

/** AGENT = verified answer from the AI agent; RULES = rule-based recommender; RISK_GUARD = fixed safety reply. */
export type RecommendSource = 'AGENT' | 'RULES' | 'RISK_GUARD'

/** The agent paused: nothing fits the budget, and only the user may raise it. */
export interface BudgetQuestion {
  threadId: string
  currentMaxPrice: number
  /** Limits that stay, whatever the answer is. */
  excludedAllergens: string[]
  /** Whole amounts that make at least one more meal affordable; may be empty. */
  suggestedMaxPrices: number[]
  maxAllowedPrice: number
}

export interface BudgetAnswer {
  threadId: string
  decision: 'raise_budget' | 'decline'
  maxPrice?: number
  note?: string
}

export interface RecommendResponse {
  sessionId: string
  source: RecommendSource
  /** Why RULES was used instead of the agent (null for AGENT and RISK_GUARD). */
  fallbackReason: string | null
  text: string
  meals: MealResponse[]
  /** Id of the stored agent trace (see the Trace page); null unless source is AGENT, and null for a question. */
  traceId: string | null
  /** Set when the agent needs an answer before it can go on; `text` is the question. */
  question: BudgetQuestion | null
}

export function recommend(sessionId: string, message: string): Promise<RecommendResponse> {
  return apiFetch<RecommendResponse>(`/api/v1/sessions/${encodeURIComponent(sessionId)}/recommend`, {
    method: 'POST',
    body: JSON.stringify({ message }),
  })
}

/** Answers the agent's question; the paused run continues and the reply is a normal recommendation. */
export function answerQuestion(sessionId: string, answer: BudgetAnswer): Promise<RecommendResponse> {
  return apiFetch<RecommendResponse>(`/api/v1/sessions/${encodeURIComponent(sessionId)}/recommend/resume`, {
    method: 'POST',
    body: JSON.stringify(answer),
  })
}
