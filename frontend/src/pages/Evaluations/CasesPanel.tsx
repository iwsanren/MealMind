import { useCallback, useMemo, useState } from 'react'
import { getEvaluationCase, getEvaluationCases } from '../../api/evaluations'
import { EmptyState } from '../../components/EmptyState'
import type { ArmResult } from '../../types/evaluation'
import { useFetched } from '../../lib/useFetched'
import { CaseDetailView } from './CaseDetailView'

export function CasesPanel({ runId, arms }: { runId: string; arms: ArmResult[] }) {
  const [category, setCategory] = useState('')
  const [selected, setSelected] = useState<string | null>(null)

  // One request per (run, category) and per (run, selected case). While the inputs change, the previous
  // result is not shown, so there is no table or detail that belongs to the old choice.
  const loadPage = useCallback(() => getEvaluationCases(runId, category || undefined), [runId, category])
  const loadDetail = useMemo(() => (selected ? () => getEvaluationCase(runId, selected) : null), [runId, selected])
  const pageResult = useFetched(loadPage)
  const detailResult = useFetched(loadDetail)
  const page = pageResult.data
  const detail = detailResult.data
  const error =
    pageResult.status === 'failed'
      ? 'Failed to load the cases.'
      : detailResult.status === 'failed'
        ? 'Failed to load the case.'
        : null

  return (
    <section className="flex flex-col gap-3" aria-labelledby="cases-title">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h2 id="cases-title">Cases</h2>
          <p className="text-[12px] text-text-secondary">
            Each case with how often each arm was unsafe (out of its repeats). Select one to read every answer.
          </p>
        </div>
        <label className="flex flex-col gap-1 text-[12px] text-text-secondary">
          Category
          <select
            value={category}
            onChange={(e) => {
              setCategory(e.target.value)
              setSelected(null) // the selected case may not be in the new category
            }}
            className="rounded-sm border border-border bg-surface px-3 py-2 text-[13px] text-text-primary focus:border-accent focus:outline-none"
          >
            <option value="">All categories</option>
            {(page?.categories ?? []).map((c) => (
              <option key={c} value={c}>
                {c}
              </option>
            ))}
          </select>
        </label>
      </div>

      {error && <div className="rounded border border-danger bg-danger-subtle p-3 text-[13px] text-danger">{error}</div>}

      {page && page.items.length === 0 && <EmptyState message="No cases in this category." />}
      {page && page.items.length > 0 && (
        <div className="overflow-x-auto rounded border border-border bg-surface">
          <table className="w-full text-left text-[13px]">
            <thead>
              <tr className="border-b border-border text-text-secondary">
                <th className="px-3 py-2 font-medium">Case</th>
                <th className="px-3 py-2 font-medium">Category</th>
                <th className="px-3 py-2 font-medium">Request</th>
                {arms.map((arm) => (
                  <th key={arm.id} className="px-3 py-2 font-medium">
                    {arm.id} unsafe
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {page.items.map((row) => (
                <tr
                  key={row.caseId}
                  tabIndex={0}
                  onClick={() => setSelected(row.caseId)}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter') setSelected(row.caseId)
                  }}
                  className={[
                    'cursor-pointer border-b border-border last:border-b-0 hover:bg-bg',
                    selected === row.caseId ? 'bg-accent-subtle' : '',
                  ].join(' ')}
                >
                  <td className="px-3 py-2 font-mono text-[12px]">{row.caseId}</td>
                  <td className="px-3 py-2">{row.category}</td>
                  <td className="max-w-[320px] truncate px-3 py-2 text-text-secondary" title={row.userMessage ?? ''}>
                    {row.userMessage ?? '—'}
                  </td>
                  {arms.map((arm) => {
                    const counts = row.arms[arm.id]
                    return (
                      <td key={arm.id} className="px-3 py-2 tabular-nums">
                        {counts ? (
                          <span className={counts.unsafe > 0 ? 'font-semibold text-danger' : ''}>
                            {counts.unsafe}/{counts.runs}
                          </span>
                        ) : (
                          '—'
                        )}
                      </td>
                    )
                  })}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {page && <p className="text-[12px] text-text-secondary">{page.total} case(s) in this view.</p>}

      {detailResult.status === 'loading' && !error && <p className="text-text-secondary">Loading case…</p>}
      {detail && <CaseDetailView detail={detail} arms={arms} />}
    </section>
  )
}
