import { useMemo } from 'react'
import { useSearchParams } from 'react-router-dom'
import { getEvaluationRun, listEvaluationRuns } from '../../api/evaluations'
import { EmptyState } from '../../components/EmptyState'
import { ApiError } from '../../lib/apiClient'
import { useFetched } from '../../lib/useFetched'
import { BreakdownSection } from './BreakdownSection'
import { CasesPanel } from './CasesPanel'
import { ComparisonView } from './ComparisonView'
import { DataBanner } from './DataBanner'
import { formatDate } from './format'
import { HeadlineChart } from './HeadlineChart'
import { LatencySection } from './LatencySection'
import { MetricsTable } from './MetricsTable'

const SELECT =
  'rounded-sm border border-border bg-surface px-3 py-2 text-[13px] text-text-primary focus:border-accent focus:outline-none'

function errorText(err: unknown, fallback: string): string {
  return err instanceof ApiError ? err.message : fallback
}

export function EvaluationsPage() {
  const list = useFetched(listEvaluationRuns)
  // The whole selection lives in the URL (?run=&base=&arm=&metric=), so a view can be linked and the back button works.
  const [params, setParams] = useSearchParams()

  // A list that failed to load shows as "no runs" plus the error message, as before.
  const runs = list.status === 'failed' ? [] : list.data
  // Until the user picks a run, the newest one is shown.
  const runId = params.get('run') ?? runs?.[0]?.runId ?? null
  const baseParam = params.get('base')
  const baseId = baseParam === runId ? null : baseParam // a run is never compared with itself
  const comparing = runId !== null && baseId !== null

  const loadRun = useMemo(() => (runId && !comparing ? () => getEvaluationRun(runId) : null), [runId, comparing])
  const runResult = useFetched(loadRun)
  const run = runResult.data

  const error =
    list.status === 'failed'
      ? errorText(list.error, 'Failed to load the evaluation runs.')
      : runResult.status === 'failed'
        ? errorText(runResult.error, 'Failed to load this run.')
        : null

  function select(changes: Record<string, string>) {
    const next = new URLSearchParams(params)
    if (runId) next.set('run', runId) // a link to a comparison names both runs, also when the newest was only the default
    for (const [key, value] of Object.entries(changes)) {
      if (value) next.set(key, value)
      else next.delete(key)
    }
    if (next.get('base') === next.get('run')) next.delete('base')
    setParams(next)
  }

  return (
    <div className="mx-auto flex max-w-6xl flex-col gap-8 px-6 py-10">
      <header className="flex flex-wrap items-end justify-between gap-4">
        <div className="flex flex-col gap-1">
          <h1>Evaluations</h1>
          <p className="text-text-secondary">How a single model call, a verified call and the agent compare on a fixed set of cases.</p>
        </div>
        {runs && runs.length > 0 && (
          <div className="flex flex-wrap gap-4">
            <label className="flex flex-col gap-1 text-[12px] text-text-secondary">
              Run
              <select value={runId ?? ''} onChange={(e) => select({ run: e.target.value })} className={SELECT}>
                {runs.map((r) => (
                  <option key={r.runId} value={r.runId}>
                    {r.title} · {formatDate(r.createdAt)}
                  </option>
                ))}
              </select>
            </label>
            <label className="flex flex-col gap-1 text-[12px] text-text-secondary">
              Compare with
              <select value={baseId ?? ''} onChange={(e) => select({ base: e.target.value })} className={SELECT}>
                <option value="">No comparison</option>
                {runs
                  .filter((r) => r.runId !== runId)
                  .map((r) => (
                    <option key={r.runId} value={r.runId}>
                      {r.title} · {formatDate(r.createdAt)}
                    </option>
                  ))}
              </select>
            </label>
          </div>
        )}
      </header>

      {error && <div className="rounded border border-danger bg-danger-subtle p-4 text-danger">{error}</div>}

      {runs && runs.length === 0 && !error && (
        <EmptyState message="No evaluation runs found. Run evaluation/run_eval.py to create one." />
      )}
      {runs === null && <p className="text-text-secondary">Loading…</p>}

      {comparing && (
        <ComparisonView
          key={`${baseId} ${runId}`}
          baseId={baseId}
          runId={runId}
          arm={params.get('arm')}
          metric={params.get('metric')}
          onSelect={select}
        />
      )}

      {run && (
        <>
          <DataBanner run={run} />

          <div className="flex flex-wrap gap-x-6 gap-y-1 text-[13px] text-text-secondary">
            <span>
              Model: <span className="text-text-primary">{run.meta.model ?? '—'}</span>
            </span>
            <span>
              Cases: <span className="text-text-primary">{run.meta.cases ?? '—'}</span> × {run.meta.repeats ?? '—'} repeats
            </span>
            {Object.entries(run.meta.promptVersions).map(([name, version]) => (
              <span key={name}>
                {name} prompt: <span className="text-text-primary">{version}</span>
              </span>
            ))}
            <span>
              Spent: <span className="text-text-primary">{run.meta.spentUsd === null ? '—' : `$${run.meta.spentUsd.toFixed(4)}`}</span>
            </span>
            <span>
              Run: <span className="font-mono text-[12px] text-text-primary">{run.runId}</span>
            </span>
          </div>

          <HeadlineChart run={run} />
          <MetricsTable run={run} />
          <BreakdownSection run={run} />

          {run.caveats.length > 0 && (
            <section className="flex flex-col gap-2 text-[13px]" aria-labelledby="caveats-title">
              <h2 id="caveats-title">Limits of this run</h2>
              <ul className="list-disc pl-5 text-text-secondary">
                {run.caveats.map((c) => (
                  <li key={c}>{c}</li>
                ))}
              </ul>
            </section>
          )}

          <CasesPanel key={run.runId} runId={run.runId} arms={run.arms} />
        </>
      )}

      {runs && runs.length > 0 && <LatencySection />}
    </div>
  )
}

export default EvaluationsPage
