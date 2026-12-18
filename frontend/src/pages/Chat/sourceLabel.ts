import type { ChatMessageData } from './ChatMessage'

/** One line saying who produced the answer, so a fallback is never mistaken for the agent. */
export function sourceLabel(message: ChatMessageData): string | null {
  if (message.source === 'AGENT') {
    return message.traceId ? `AI agent · trace ${message.traceId}` : 'AI agent'
  }
  if (message.source === 'RULES') {
    if (message.fallbackReason === 'AGENT_DISABLED' || message.fallbackReason === 'DISABLED_BY_REQUEST') {
      return 'Rule-based answer (AI agent is off)'
    }
    return `Rule-based answer · the AI agent was unavailable (${message.fallbackReason ?? 'unknown reason'})`
  }
  return null
}
