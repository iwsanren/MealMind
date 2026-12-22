import { useState, type FormEvent } from 'react'
import type { BudgetAnswer, BudgetQuestion } from '../../api/session'
import { Button } from '../../components/Button'
import { formatMoney, MEAL_CURRENCY_CODE } from '../../lib/formatMoney'

const MAX_NOTE_CHARS = 300
const FIELD =
  'rounded-sm border border-border bg-surface px-3 py-2 text-[14px] text-text-primary focus:border-accent focus:outline-none'

interface QuestionCardProps {
  question: BudgetQuestion
  /** open = waiting for an answer, busy = the answer is on its way, closed = answered, replaced or expired */
  state: 'open' | 'busy' | 'closed'
  onAnswer: (answer: BudgetAnswer) => void
}

/** The agent's budget question. The backend checks the amount again; the check here only saves a round trip. */
export function QuestionCard({ question, state, onAnswer }: QuestionCardProps) {
  const [amount, setAmount] = useState('')
  const [note, setNote] = useState('')
  const [amountError, setAmountError] = useState<string | null>(null)
  const { currentMaxPrice, maxAllowedPrice, excludedAllergens, suggestedMaxPrices } = question

  function raiseTo(maxPrice: number) {
    onAnswer({ threadId: question.threadId, decision: 'raise_budget', maxPrice, note: note.trim() || undefined })
  }

  function submitAmount(event: FormEvent) {
    event.preventDefault()
    const value = Number(amount)
    if (!(value > currentMaxPrice && value <= maxAllowedPrice)) {
      setAmountError(
        `Enter an amount above ${formatMoney(currentMaxPrice)} and up to ${formatMoney(maxAllowedPrice)}.`,
      )
      return
    }
    setAmountError(null)
    raiseTo(value)
  }

  return (
    <form
      noValidate
      onSubmit={submitAmount}
      aria-label="Budget question"
      className="w-full max-w-[80%] rounded border border-border bg-surface p-4"
    >
      {/* A disabled fieldset disables every control in it, for the mouse and for the keyboard. */}
      <fieldset disabled={state !== 'open'} className="flex flex-col gap-3 disabled:opacity-60">
        <dl className="grid grid-cols-[auto_1fr] gap-x-3 gap-y-1 text-[13px]">
          <dt className="text-text-secondary">Your budget now</dt>
          <dd>{formatMoney(currentMaxPrice)}</dd>
          <dt className="text-text-secondary">Stays excluded</dt>
          <dd>{excludedAllergens.length > 0 ? excludedAllergens.join(', ') : 'No allergens'}</dd>
        </dl>

        {suggestedMaxPrices.length > 0 && (
          <div className="flex flex-wrap items-center gap-2">
            <span className="text-[13px] text-text-secondary">Raise it to</span>
            {suggestedMaxPrices.map((price) => (
              <Button key={price} type="button" variant="secondary" onClick={() => raiseTo(price)}>
                {formatMoney(price)}
              </Button>
            ))}
          </div>
        )}

        <div className="flex flex-wrap items-end gap-2">
          <label className="flex flex-col gap-1 text-[13px] text-text-secondary">
            Another amount ({MEAL_CURRENCY_CODE})
            <input
              type="number"
              inputMode="decimal"
              step="0.01"
              value={amount}
              onChange={(e) => setAmount(e.target.value)}
              aria-invalid={amountError !== null}
              className={`w-32 ${FIELD}`}
            />
          </label>
          <Button type="submit" variant="secondary">
            Use this amount
          </Button>
        </div>
        {amountError && (
          <div role="alert" className="text-[13px] text-danger">
            {amountError}
          </div>
        )}

        <label className="flex flex-col gap-1 text-[13px] text-text-secondary">
          Comment (optional)
          <input
            type="text"
            maxLength={MAX_NOTE_CHARS}
            value={note}
            onChange={(e) => setNote(e.target.value)}
            className={FIELD}
          />
        </label>

        <div>
          <Button
            type="button"
            variant="ghost"
            onClick={() =>
              onAnswer({ threadId: question.threadId, decision: 'decline', note: note.trim() || undefined })
            }
          >
            No thanks, keep my budget
          </Button>
        </div>
      </fieldset>
      {state === 'closed' && <p className="mt-3 text-[12px] text-text-secondary">This question is closed.</p>}
    </form>
  )
}
