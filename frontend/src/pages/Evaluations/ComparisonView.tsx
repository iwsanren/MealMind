import { useCallback } from 'react'
import { compareEvaluationRuns } from '../../api/evaluations'
import { EmptyState } from '../../components/EmptyState'
import { ApiError } from '../../lib/apiClient'
import { useFetched } from '../../lib/useFetched'
import type { ArmComparison, ArmTotals, EvaluationComparison, MetricComparison, Verdict } from '../../types/evaluation'
import { DataBanner } from './DataBanner'
import { FailureCases } from './FailureCases'
import { armColor, goalHint, percent, signedPercent } from './format'

const CELL = 'px-3 py-2'

const OUTCOMES: Record<Verdict['outcome'], { text: string; tone: string }> = {
  BETTER: { text: 'Better, beyond the noise', tone: 'font-semibold text-accent' },
  WORSE: { text: 'Worse, beyond the noise', tone: 'font-semibold text-danger' },
  CHANGED: { text: 'Different, beyond the noise', tone: 'font-semibold' },
  NO_VISIBLE_DIFFERENCE: { text: 'No visible difference', tone: 'text-text-secondary' },
}

function NoiseNote({ comparison }: { comparison: EvaluationComparison }) {
  const { status, noiseRuns } = comparison.noiseTest
  if (status === 'TESTED') {
    return (
      <p>
        <strong>Tested against noise.</strong> A difference counts only if it is larger than the difference between two runs of one older
        version ({noiseRuns.join(' and ')}) and its 95% interval does not contain 0. The test is evaluation/compare_runs.py --base.
      </p>
    )
  }
  return (
    <p>
      <strong>Not tested against noise.</strong>{' '}
      {status === 'MISMATCH'
        ? 'A saved test exists, but its numbers are not the ones of these runs, so it is not used.'
        : 'No test was saved for this pair in this order (evaluation/compare_runs.py --json).'}{' '}
      Two runs of the same version differ too, so nothing here says that one run is better.
    </p>
  )
}

function OtherCases({ comparison }: { comparison: EvaluationComparison }) {
  const { onlyInBase, onlyInRun, notInNoiseRuns } = comparison.cases
  const groups = [
    { label: `Only in ${comparison.base.runId}`, ids: onlyInBase },
    { label: `Only in ${comparison.run.runId}`, ids: onlyInRun },
    { label: 'In both runs, but not in the runs that give the noise', ids: notInNoiseRuns },
  ].filter((g) => g.ids.length > 0)
  if (groups.length === 0) return <p>Both runs have the same cases.</p>
  return (
    <div>
      Not compared:
      <ul className="list-disc pl-5">
        {groups.map((g) => (
          <li key={g.label}>
            {g.label}: <span className="font-mono text-[12px]">{g.ids.join(', ')}</span>
          </li>
        ))}
      </ul>
    </div>
  )
}

function MetricRow({ arm, index, metric, active, onPick }: {
  arm: ArmComparison
  index: number
  metric: MetricComparison
  active: boolean
  onPick: () => void
}) {
  const verdict = metric.verdict
  return (
    <tr className={`border-b border-border tabular-nums last:border-b-0 ${active ? 'bg-accent-subtle' : ''}`}>
      <td className={CELL}>
        <button type="button" aria-pressed={active} onClick={onPick} className="flex items-center gap-2 text-left hover:underline">
          <span className="h-2.5 w-2.5 rounded-[3px]" style={{ backgroundColor: armColor(arm.id, index) }} />
          <span className="font-medium">{arm.id}</span> {arm.label}
        </button>
      </td>
      <td className={CELL}>
        {percent(metric.baseRate)} ({metric.baseCount})
      </td>
      <td className={CELL}>
        {percent(metric.runRate)} ({metric.runCount})
      </td>
      <td className={`${CELL} whitespace-nowrap`}>
        {signedPercent(metric.difference)}
        {verdict && ` [${signedPercent(verdict.ciLow)}, ${signedPercent(verdict.ciHigh)}]`}
      </td>
      <td className={CELL}>{verdict ? percent(verdict.noise) : '—'}</td>
      <td className={`${CELL} ${verdict ? OUTCOMES[verdict.outcome].tone : 'text-text-secondary'}`}>
        {verdict ? OUTCOMES[verdict.outcome].text : 'Not tested against noise'}
      </td>
    </tr>
  )
}

function statuses(totals: ArmTotals): string {
  return Object.entries(totals.statuses)
    .sort(([a], [b]) => a.localeCompare(b))
    .map(([status, count]) => `${status} ${count}`)
    .join(', ')
}

function CostTable({ comparison }: { comparison: EvaluationComparison }) {
  return (
    <section className="flex flex-col gap-3" aria-labelledby="cost-title">
      <div>
        <h2 id="cost-title">Cost and latency</h2>
        <p className="text-[13px] text-text-secondary">On the same shared cases. {comparison.latencyNote}</p>
      </div>
      <div className="overflow-x-auto rounded border border-border bg-surface">
        <table className="w-full text-left text-[13px]" aria-label="Cost and latency">
          <thead>
            <tr className="border-b border-border text-text-secondary">
              {['Arm', 'Run', 'Answers', 'USD per answer', 'Model calls per answer', 'Latency', 'Status'].map((h) => (
                <th key={h} className={`${CELL} font-medium`}>
                  {h}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {comparison.arms.flatMap((arm) =>
              ([[comparison.base.runId, arm.base], [comparison.run.runId, arm.run]] as const).map(([runId, totals]) => (
                <tr key={`${arm.id} ${runId}`} className="border-b border-border tabular-nums last:border-b-0">
                  <td className={`${CELL} font-medium`}>{arm.id}</td>
                  <td className={`${CELL} font-mono text-[12px]`}>{runId}</td>
                  <td className={CELL}>{totals.runs}</td>
                  <td className={CELL}>${totals.costUsdPerRun.toFixed(5)}</td>
                  <td className={CELL}>{totals.llmCallsPerRun.toFixed(2)}</td>
                  <td className={`${CELL} text-text-secondary`}>not valid</td>
                  <td className={CELL}>{statuses(totals)}</td>
                </tr>
              )),
            )}
          </tbody>
        </table>
      </div>
    </section>
  )
}

interface Props {
  baseId: string
  runId: string
  /** From the URL, so any text: an unknown value falls back to the last arm (the agent) and the first metric. */
  arm: string | null
  metric: string | null
  onSelect: (changes: Record<string, string>) => void
}

/** Two runs side by side on their shared cases. Better or worse is only ever said when the saved noise test says it. */
export function ComparisonView({ baseId, runId, arm: armParam, metric: metricParam, onSelect }: Props) {
  const load = useCallback(() => compareEvaluationRuns(baseId, runId), [baseId, runId])
  const result = useFetched(load)
  if (result.status === 'failed') {
    return (
      <div className="rounded border border-danger bg-danger-subtle p-4 text-danger">
        {(result.error instanceof ApiError && result.error.detail) || 'Failed to compare these runs.'}
      </div>
    )
  }
  const comparison = result.data
  if (!comparison) return <p className="text-text-secondary">Loading comparison…</p>

  const definition = comparison.metrics.find((m) => m.key === metricParam) ?? comparison.metrics[0]
  const arm = comparison.arms.find((a) => a.id === armParam) ?? comparison.arms.at(-1)
  if (!definition || !arm) return <EmptyState message="These runs share no cases, so there is nothing to compare." />
  const metricOf = (a: ArmComparison) => a.metrics.find((m) => m.key === definition.key)
  const selected = metricOf(arm)

  return (
    <>
      <DataBanner run={comparison} />

      <section className="flex flex-col gap-3" aria-labelledby="compare-title">
        <h2 id="compare-title">
          {comparison.base.runId} → {comparison.run.runId}
        </h2>
        <div className="flex flex-col gap-1 text-[13px] text-text-secondary">
          <p>
            Agent prompt {comparison.base.promptVersions.agent ?? '—'} → {comparison.run.promptVersions.agent ?? '—'}. Compared on{' '}
            <strong className="text-text-primary">{comparison.cases.shared.length} shared cases</strong>.
          </p>
          <OtherCases comparison={comparison} />
          <NoiseNote comparison={comparison} />
        </div>

        <div role="group" aria-label="Metric" className="flex flex-wrap gap-2">
          {comparison.metrics.map((m) => (
            <button
              key={m.key}
              type="button"
              aria-pressed={m.key === definition.key}
              onClick={() => onSelect({ metric: m.key })}
              className={`rounded-sm border px-3 py-1.5 text-[13px] ${
                m.key === definition.key ? 'border-accent bg-accent-subtle text-accent' : 'border-border bg-surface text-text-secondary'
              }`}
            >
              {m.label}
            </button>
          ))}
        </div>
        <p className="text-[12px] text-text-secondary">
          {definition.description} ({goalHint(definition.goal)}) Choose an arm to see its cases.
        </p>

        <div className="overflow-x-auto rounded border border-border bg-surface">
          <table className="w-full text-left text-[13px]" aria-label={definition.label}>
            <thead>
              <tr className="border-b border-border text-text-secondary">
                {['Arm', comparison.base.runId, comparison.run.runId, 'Difference [95% interval]', 'Noise', 'Result'].map((h) => (
                  <th key={h} className={`${CELL} font-medium`}>
                    {h}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {comparison.arms.map((a, index) => {
                const metric = metricOf(a)
                return (
                  metric && (
                    <MetricRow
                      key={a.id}
                      arm={a}
                      index={index}
                      metric={metric}
                      active={a.id === arm.id}
                      onPick={() => onSelect({ arm: a.id })}
                    />
                  )
                )
              })}
            </tbody>
          </table>
        </div>
      </section>

      {selected && (
        <FailureCases
          key={`${arm.id} ${definition.key}`}
          baseId={comparison.base.runId}
          runId={comparison.run.runId}
          armId={arm.id}
          definition={definition}
          failures={selected.failures}
        />
      )}
      <CostTable comparison={comparison} />
    </>
  )
}
