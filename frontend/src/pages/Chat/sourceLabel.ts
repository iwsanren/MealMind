import type { ChatMessageData } from './ChatMessage'

/** The agent works, but today's money is spent (daily caps of ai-service). The day changes at midnight UTC. */
const DAILY_CAPS: Record<string, string> = {
  AGENT_USER_DAILY_LIMIT: 'Rule-based answer · you have used up your AI budget for today. The AI agent is back at 00:00 UTC.',
  AGENT_DAILY_LIMIT: "Rule-based answer · today's AI budget of this site is used up. The AI agent is back at 00:00 UTC.",
}

/** One line saying who produced the answer, so a fallback is never mistaken for the agent. */
export function sourceLabel(message: ChatMessageData): string | null {
  if (message.source === 'AGENT') {
    return message.traceId ? `AI agent · trace ${message.traceId}` : 'AI agent'
  }
  if (message.source === 'RULES') {
    if (message.fallbackReason === 'AGENT_DISABLED' || message.fallbackReason === 'DISABLED_BY_REQUEST') {
      return 'Rule-based answer (AI agent is off)'
    }
    const dailyCap = message.fallbackReason ? DAILY_CAPS[message.fallbackReason] : undefined
    if (dailyCap) return dailyCap
    return `Rule-based answer · the AI agent was unavailable (${message.fallbackReason ?? 'unknown reason'})`
  }
  return null
}
