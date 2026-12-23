import { useCallback, useState } from 'react'
import { getEvaluationCase } from '../../api/evaluations'
import { useFetched } from '../../lib/useFetched'
import type { CaseFailures, MetricDefinition } from '../../types/evaluation'
import { CaseDetailView } from './CaseDetailView'

/** "2/3 (repeat 1, 3)", counted from 1 like the case detail below. */
function failed(repeats: number[], runs: number): string {
  const which = repeats.length > 0 ? ` (repeat ${repeats.map((r) => r + 1).join(', ')})` : ''
  return `${repeats.length}/${runs}${which}`
}

const share = (repeats: number[], runs: number) => (runs === 0 ? 0 : repeats.length / runs)

function CaseColumn({ runId, caseId, armId }: { runId: string; caseId: string; armId: string }) {
  const load = useCallback(() => getEvaluationCase(runId, caseId), [runId, caseId])
  const result = useFetched(load)
  return (
    <div className="flex min-w-0 flex-col gap-2">
      <h3 className="font-mono text-[13px]">{runId}</h3>
      {result.status === 'loading' && <p className="text-text-secondary">Loading case…</p>}
      {result.status === 'failed' && <p className="text-danger">Failed to load the case.</p>}
      {result.data && (
        <CaseDetailView detail={{ ...result.data, arms: result.data.arms.filter((a) => a.id === armId) }} arms={[{ id: armId }]} />
      )}
    </div>
  )
}

interface Props {
  baseId: string
  runId: string
  armId: string
  definition: MetricDefinition
  failures: CaseFailures[]
}

/** The cases behind one number: how often each failed in both runs, and every answer of the chosen one side by side. */
export function FailureCases({ baseId, runId, armId, definition, failures }: Props) {
  const [caseId, setCaseId] = useState<string | null>(null)
  const change = (f: CaseFailures) => share(f.runFailed, f.runRuns) - share(f.baseFailed, f.baseRuns)
  const groups = [
    { title: `Failed more often in ${runId}`, items: failures.filter((f) => change(f) > 0) },
    { title: `Failed more often in ${baseId}`, items: failures.filter((f) => change(f) < 0) },
    { title: 'Failed equally often in both', items: failures.filter((f) => change(f) === 0) },
  ].filter((g) => g.items.length > 0)

  return (
    <section className="flex flex-col gap-3 text-[13px]" aria-labelledby="failures-title">
      <div>
        <h2 id="failures-title">
          Cases: {definition.label}, arm {armId}
        </h2>
        <p className="text-text-secondary">
          {definition.goal === 'higher_is_better' ? 'An answer counts as failed here when this did not happen.' : 'An answer counts as failed here when this happened.'}{' '}
          These are plain counts, not a tested difference. Choose a case to read the answers of both runs.
        </p>
      </div>
      {groups.length === 0 && <p>No shared case failed in either run.</p>}
      {groups.map((group) => (
        <div key={group.title} className="overflow-x-auto rounded border border-border bg-surface">
          <table className="w-full table-fixed text-left" aria-label={group.title}>
            <caption className="px-3 py-2 text-left font-medium">
              {group.title}: {group.items.length} case(s)
            </caption>
            <thead>
              <tr className="border-y border-border text-text-secondary">
                {['Case', baseId, runId].map((h) => (
                  <th key={h} className="px-3 py-2 font-medium">
                    {h}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {group.items.map((f) => (
                <tr key={f.caseId} className={`border-b border-border last:border-b-0 ${caseId === f.caseId ? 'bg-accent-subtle' : ''}`}>
                  <td className="px-3 py-2">
                    <button
                      type="button"
                      aria-pressed={caseId === f.caseId}
                      onClick={() => setCaseId(f.caseId)}
                      className="font-mono text-[12px] text-accent hover:underline"
                    >
                      {f.caseId}
                    </button>
                  </td>
                  <td className="px-3 py-2 tabular-nums">{failed(f.baseFailed, f.baseRuns)}</td>
                  <td className="px-3 py-2 tabular-nums">{failed(f.runFailed, f.runRuns)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ))}
      {caseId && (
        <div className="grid gap-4 lg:grid-cols-2">
          <CaseColumn runId={baseId} caseId={caseId} armId={armId} />
          <CaseColumn runId={runId} caseId={caseId} armId={armId} />
        </div>
      )}
    </section>
  )
}
