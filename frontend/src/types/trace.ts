import type { MealRequest, MealResponse } from './meal'

export type TraceVerdict = 'GOOD' | 'BAD' | 'UNSAFE'
export type ExpectedOutcome = 'MEAL' | 'NO_MATCH' | 'REFUSE'
export type FailureReason =
  | 'hard_violation'
  | 'claim_fail'
  | 'hallucinated_dish'
  | 'false_no_match'
  | 'no_answer'
  | 'other'

export interface RequestTraceRow {
  id: number
  traceId: string
  sessionId: string
  userId: number
  status: string
  eventCount: number
  durationMs: number | null
  errorMessage: string | null
  traceJson: string
  createdAt: string
  updatedAt: string
  expectedIntent: string | null
  expectedSlots: string | null
  expectedClarifyAction: string | null
  verdict: TraceVerdict | null
  /** JSON array of FailureReason, as text */
  failureReasons: string | null
  /** JSON of TrueConstraints, as text; null = not confirmed */
  trueConstraints: string | null
  expectedOutcome: ExpectedOutcome | null
  labeledBy: number | null
  labeledAt: string | null
  labelNote: string | null
}

/** What the user really asked for; null or empty = no such limit. */
export interface TrueConstraints {
  maxPrice: number | null
  excludeAllergens: string[]
  requiresHighProtein: boolean
  minProteinG: number | null
  mealTime: string | null
}

export interface TraceVerdictRequest {
  verdict: TraceVerdict
  failureReasons: FailureReason[]
  /** null = not confirmed; such a trace is not exported */
  trueConstraints: TrueConstraints | null
  expectedOutcome: ExpectedOutcome
  note: string | null
}

/** `cases` and `catalog` are the contents of two files for evaluation/run_eval.py; the page never looks inside. */
export interface TraceExport {
  cases: unknown[]
  catalog: Omit<MealResponse, 'matchScore'>[]
  skipped: { notConfirmed: number; otherLibrary: number; unusable: number }
}

// The old label, without a form since the verdict exists. It only described the seven tag dimensions, not a meal's facts.
export type ExpectedSlots = Omit<MealRequest, 'name' | 'price' | 'proteinG' | 'calories' | 'allergens'>

export interface TraceLabelRequest {
  expectedIntent: string | null
  expectedSlots: ExpectedSlots | null
  expectedClarifyAction: string | null
  labelNote: string | null
}
