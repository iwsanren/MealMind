import { describe, expect, it } from 'vitest'
import type { ChatMessageData } from './ChatMessage'
import { sourceLabel } from './sourceLabel'

const message = (extra: Partial<ChatMessageData>): ChatMessageData => ({ id: '1', role: 'assistant', text: 't', ...extra })

describe('sourceLabel', () => {
  it('labels an agent answer, with the trace id when there is one', () => {
    expect(sourceLabel(message({ source: 'AGENT', traceId: 'tr_1' }))).toBe('AI agent · trace tr_1')
    expect(sourceLabel(message({ source: 'AGENT', traceId: null }))).toBe('AI agent')
    expect(sourceLabel(message({ source: 'AGENT' }))).toBe('AI agent')
  })

  it('labels a rule answer given because the agent is switched off', () => {
    expect(sourceLabel(message({ source: 'RULES', fallbackReason: 'AGENT_DISABLED' }))).toBe(
      'Rule-based answer (AI agent is off)',
    )
    expect(sourceLabel(message({ source: 'RULES', fallbackReason: 'DISABLED_BY_REQUEST' }))).toBe(
      'Rule-based answer (AI agent is off)',
    )
  })

  it('labels a rule answer after an agent failure with the reason', () => {
    expect(sourceLabel(message({ source: 'RULES', fallbackReason: 'AGENT_TIMEOUT' }))).toBe(
      'Rule-based answer · the AI agent was unavailable (AGENT_TIMEOUT)',
    )
  })

  it('says whose daily budget is used up and when the agent is back', () => {
    expect(sourceLabel(message({ source: 'RULES', fallbackReason: 'AGENT_USER_DAILY_LIMIT' }))).toBe(
      'Rule-based answer · you have used up your AI budget for today. The AI agent is back at 00:00 UTC.',
    )
    expect(sourceLabel(message({ source: 'RULES', fallbackReason: 'AGENT_DAILY_LIMIT' }))).toBe(
      "Rule-based answer · today's AI budget of this site is used up. The AI agent is back at 00:00 UTC.",
    )
  })

  it('says "unknown reason" when a rule answer has no reason', () => {
    expect(sourceLabel(message({ source: 'RULES', fallbackReason: null }))).toBe(
      'Rule-based answer · the AI agent was unavailable (unknown reason)',
    )
  })

  it('has no label for a risk-guard answer or a message without a source', () => {
    expect(sourceLabel(message({ source: 'RISK_GUARD' }))).toBeNull()
    expect(sourceLabel(message({ role: 'user' }))).toBeNull()
  })
})
