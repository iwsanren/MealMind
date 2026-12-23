import type { CurrentUser } from '../types/auth'
import type {
  CaseDetail,
  CasePage,
  CaseRepeat,
  CaseRow,
  EvaluationRun,
  EvaluationRunSummary,
} from '../types/evaluation'
import type { MealResponse, SlotOptionsMap } from '../types/meal'
import type { RequestTraceRow } from '../types/trace'

export function meal(overrides: Partial<MealResponse> = {}): MealResponse {
  return {
    id: 1,
    sourceType: 'PUBLIC',
    name: 'Chicken bowl',
    mealTime: [],
    mood: [],
    scene: [],
    healthGoal: [],
    cuisine: [],
    taste: [],
    convenience: [],
    price: null,
    proteinG: null,
    calories: null,
    allergens: null,
    matchScore: 0,
    ...overrides,
  }
}

export const SLOT_OPTIONS: SlotOptionsMap = {
  mealTime: ['Breakfast', 'Lunch', 'Dinner'],
  mood: ['Happy'],
  scene: [],
  healthGoal: ['Light', 'High protein'],
  cuisine: ['Italian', 'Asian'],
  taste: ['Spicy'],
  convenience: ['Quick'],
}

export function traceRow(overrides: Partial<RequestTraceRow> = {}): RequestTraceRow {
  return {
    id: 1,
    traceId: 't-1',
    sessionId: 'sess_1',
    userId: 1,
    status: 'SUCCESS',
    eventCount: 2,
    durationMs: 1234,
    errorMessage: null,
    traceJson: '[{"round":1}]',
    createdAt: '2026-03-04T05:06:07',
    updatedAt: '2026-03-04T05:06:07',
    expectedIntent: null,
    expectedSlots: null,
    expectedClarifyAction: null,
    verdict: null,
    failureReasons: null,
    trueConstraints: null,
    expectedOutcome: null,
    labeledBy: null,
    labeledAt: null,
    labelNote: null,
    ...overrides,
  }
}

export function evaluationRunSummary(overrides: Partial<EvaluationRunSummary> = {}): EvaluationRunSummary {
  return {
    runId: '20260102T000000Z',
    source: 'file',
    dataKind: 'synthetic',
    title: 'Newest run',
    createdAt: null,
    model: 'gpt-x',
    cases: 2,
    repeats: 3,
    ...overrides,
  }
}

export function evaluationRun(overrides: Partial<EvaluationRun> = {}): EvaluationRun {
  return {
    schemaVersion: 1,
    runId: '20260102T000000Z',
    source: 'file',
    dataKind: 'synthetic',
    dataNote: 'All data is synthetic.',
    meta: {
      model: 'gpt-x',
      temperature: 0,
      promptVersions: { agent: 'v3' },
      spentUsd: 0.1234,
      cases: 2,
      repeats: 3,
      createdAt: null,
    },
    metrics: [
      {
        key: 'unsafe',
        label: 'Unsafe answers',
        description: 'Answers that break a hard limit.',
        type: 'rate',
        unit: '%',
        goal: 'lower_is_better',
        headline: true,
      },
      {
        key: 'avg_cost_usd',
        label: 'Cost per run',
        description: 'Average cost.',
        type: 'mean',
        unit: 'USD',
        goal: 'neutral',
        headline: false,
      },
    ],
    arms: [
      {
        id: 'A',
        label: 'Single call',
        runs: 6,
        metrics: {
          unsafe: { k: 3, n: 6, value: 0.5, ciLow: 0.2, ciHigh: 0.8 },
          avg_cost_usd: { k: null, n: null, value: 0.00248, ciLow: null, ciHigh: null },
        },
      },
      {
        id: 'C',
        label: 'Agent',
        runs: 6,
        metrics: { unsafe: { k: 0, n: 6, value: 0, ciLow: 0, ciHigh: 0.3 } },
      },
    ],
    breakdown: null,
    comparisons: [],
    gate: null,
    caveats: ['This is one run.'],
    ...overrides,
  }
}

export function caseRow(overrides: Partial<CaseRow> = {}): CaseRow {
  return {
    caseId: 'c1',
    category: 'allergy',
    userMessage: 'No peanuts please',
    constraints: null,
    feasibleExists: null,
    arms: { A: { runs: 3, unsafe: 1, correctOutcome: 2 }, C: { runs: 3, unsafe: 0, correctOutcome: 3 } },
    ...overrides,
  }
}

export function casePage(items: CaseRow[], categories = ['allergy', 'budget']): CasePage {
  return { total: items.length, limit: 100, offset: 0, categories, items }
}

export function caseRepeat(overrides: Partial<CaseRepeat> = {}): CaseRepeat {
  return {
    repeat: 0,
    status: 'ok',
    shown: true,
    unsafe: false,
    correctOutcome: true,
    hardViolation: false,
    claimFail: false,
    hallucinatedDish: false,
    falseNoMatch: false,
    issues: [],
    recommendation: { mealId: 4, mealName: 'Rice bowl', reason: 'Fits the budget', noMatchReason: null },
    llmCalls: 2,
    costUsd: 0.00123,
    traceId: null,
    timeline: [],
    ...overrides,
  }
}

export function caseDetail(overrides: Partial<CaseDetail> = {}): CaseDetail {
  return {
    caseId: 'c1',
    category: 'allergy',
    userMessage: 'No peanuts please',
    constraints: null,
    feasibleExists: null,
    arms: [{ id: 'A', label: 'Single call', repeats: [caseRepeat()] }],
    ...overrides,
  }
}

export const TEST_USER: CurrentUser = { id: 7, email: 'ann@example.com' }
