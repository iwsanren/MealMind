import type { ExpectedOutcome, RequestTraceRow, TrueConstraints } from '../../types/trace'

/** What the agent run in a trace says about itself: the starting point for a person who labels it. */
export interface TraceFacts {
  userMessage: string | null
  suggestedOutcome: ExpectedOutcome
  extracted: TrueConstraints
}

/** ai-service asks for this much when a user only says "high protein" (HIGH_PROTEIN_G_PER_SERVING). */
const HIGH_PROTEIN_G = 10

interface TraceEvent {
  type?: string
  user_message?: string
  tool?: string
  arguments?: { meal_time?: string[] }
  question?: { current_max_price?: number }
  decision?: string
  constraints?: { max_price?: number | null; exclude_allergens?: string[]; min_protein_g?: number | null }
  recommendation?: { meal_id: number | null } | null
}

function parseEvents(traceJson: string): TraceEvent[] {
  try {
    const parsed: unknown = JSON.parse(traceJson)
    return Array.isArray(parsed) ? (parsed as TraceEvent[]) : []
  } catch {
    return []
  }
}

export function readTraceFacts(trace: RequestTraceRow): TraceFacts {
  const events = parseEvents(trace.traceJson)
  const find = (type: string) => events.find((event) => event.type === type)
  const final = find('final')
  const constraints = final?.constraints
  const minProtein = constraints?.min_protein_g ?? null
  const searched = events.find((event) => event.tool === 'search_meals')?.arguments?.meal_time ?? []

  // The evaluation never asks back, so a run that did is labeled by its message: the budget the user named first, and
  // "nothing fits" when a meal only fitted after the user had raised it.
  const question = find('interrupt')?.question
  const raised = events.some((event) => event.type === 'resume' && event.decision === 'raise_budget')
  const saidNoMatch = final?.recommendation?.meal_id === null

  return {
    userMessage: find('run_start')?.user_message ?? null,
    suggestedOutcome: raised || saidNoMatch ? 'NO_MATCH' : 'MEAL',
    extracted: {
      maxPrice: question?.current_max_price ?? constraints?.max_price ?? null,
      excludeAllergens: constraints?.exclude_allergens ?? [],
      requiresHighProtein: minProtein === HIGH_PROTEIN_G,
      minProteinG: minProtein === HIGH_PROTEIN_G ? null : minProtein,
      mealTime: searched.length === 1 ? searched[0] : null,
    },
  }
}

/** The stored JSON text of a label, or null when there is none or it cannot be read. */
export function parseStored<T>(text: string | null): T | null {
  if (!text) return null
  try {
    return JSON.parse(text) as T
  } catch {
    return null
  }
}
