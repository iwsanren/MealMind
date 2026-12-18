import { useState } from 'react'
import { setUserId } from '../../lib/apiClient'
import { useUserId } from '../../lib/useUserId'

export function UserIdField() {
  const userId = useUserId()
  const [draft, setDraft] = useState(userId)
  const [syncedUserId, setSyncedUserId] = useState(userId)

  // When the stored user id changes (from here or from another component), restart the draft from it. This is done
  // while rendering, not in an effect, so there is no extra render with a stale draft. A `key` on the input would
  // also work, but it remounts the input and drops focus when the user presses Enter.
  if (userId !== syncedUserId) {
    setSyncedUserId(userId)
    setDraft(userId)
  }

  return (
    <label className="flex items-center gap-2 text-[13px] text-text-secondary">
      <span>User ID</span>
      <input
        type="number"
        min={1}
        value={draft}
        onChange={(e) => setDraft(e.target.value)}
        onBlur={() => setDraft(setUserId(draft))}
        onKeyDown={(e) => {
          if (e.key === 'Enter') setDraft(setUserId(draft))
        }}
        className="w-16 rounded-sm border border-border bg-surface px-2 py-1 text-[13px] text-text-primary focus:border-accent focus:outline-none"
      />
    </label>
  )
}
