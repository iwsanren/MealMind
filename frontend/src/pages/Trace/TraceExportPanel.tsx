import { useState } from 'react'
import { exportTraces } from '../../api/trace'
import { Button } from '../../components/Button'
import { buttonClassName } from '../../components/buttonClassName'
import { ApiError } from '../../lib/apiClient'
import type { TraceExport } from '../../types/trace'

type Library = 'PUBLIC' | 'PERSONAL'

function fileUrl(content: unknown): string {
  return `data:application/json;charset=utf-8,${encodeURIComponent(JSON.stringify(content, null, 1))}`
}

/** Downloads the labeled runs and the menu they need. Both files come from one answer, so they fit together. */
export function TraceExportPanel() {
  const [library, setLibrary] = useState<Library>('PUBLIC')
  const [result, setResult] = useState<TraceExport | null>(null)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function handleExport() {
    setLoading(true)
    setError(null)
    setResult(null)
    try {
      setResult(await exportTraces(library))
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Failed to export.')
    } finally {
      setLoading(false)
    }
  }

  return (
    <section
      aria-label="Export"
      className="flex flex-col gap-3 rounded border border-border bg-surface p-5 text-[13px] text-text-secondary"
    >
      <h2 className="text-[16px] font-semibold text-text-primary">Export labeled runs</h2>
      <p>For the offline evaluation. The files contain your own messages: keep them in evaluation/real/.</p>
      <fieldset className="flex gap-4">
        <legend className="mb-1 font-medium">Meal library</legend>
        {(['PUBLIC', 'PERSONAL'] as const).map((value) => (
          <label key={value} className="flex items-center gap-1">
            <input
              type="radio"
              name="library"
              checked={library === value}
              onChange={() => {
                setLibrary(value)
                setResult(null)
              }}
            />
            {value === 'PUBLIC' ? 'Public meals' : 'Personal meals'}
          </label>
        ))}
      </fieldset>
      <Button type="button" variant="secondary" disabled={loading} onClick={() => void handleExport()}>
        Prepare export
      </Button>
      {error && (
        <span role="alert" className="text-danger">
          {error}
        </span>
      )}
      {result && (
        <>
          <p>
            {result.cases.length} cases, {result.catalog.length} meals. Left out: {result.skipped.notConfirmed} without
            checked limits, {result.skipped.otherLibrary} from the other library, {result.skipped.unusable} without a
            stored chat or message.
          </p>
          {result.cases.length > 0 && (
            <div className="flex flex-wrap gap-2">
              <a href={fileUrl(result.cases)} download="cases.json" className={buttonClassName('ghost')}>
                cases.json
              </a>
              <a href={fileUrl(result.catalog)} download="catalog.json" className={buttonClassName('ghost')}>
                catalog.json
              </a>
            </div>
          )}
        </>
      )}
    </section>
  )
}
