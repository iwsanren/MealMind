import { listLatencyMeasurements } from '../../api/evaluations'
import { useFetched } from '../../lib/useFetched'
import { formatDate, seconds } from './format'

function range(low: number | null, high: number | null): string {
  return low === null || high === null ? '' : ` (95% CI ${seconds(low)}–${seconds(high)})`
}

/** Latency has its own measurement and its own block: it belongs to none of the runs above. */
export function LatencySection() {
  const result = useFetched(listLatencyMeasurements)
  if (result.status === 'failed') {
    return <p className="text-[13px] text-text-secondary">The latency measurements could not be loaded.</p>
  }
  if (!result.data || result.data.length === 0) return null

  return (
    <section className="flex flex-col gap-3 text-[13px]" aria-labelledby="latency-title">
      <div>
        <h2 id="latency-title">Latency, measured separately</h2>
        <p className="text-text-secondary">
          One run at a time, never in parallel, and every run that had to wait for the API rate limit is left out. It covers the model calls
          and the tools inside ai-service, not the Java backend, MySQL or the browser. It describes the code of its own date, not the
          evaluation runs above.
        </p>
      </div>
      {result.data.map((m) => (
        <div key={m.id} className="overflow-x-auto rounded border border-border bg-surface">
          <table className="w-full text-left" aria-label={`Latency ${m.id}`}>
            <caption className="px-3 py-2 text-left text-text-secondary">
              {formatDate(m.measuredAt)} · {m.model ?? 'unknown model'} · agent prompt {m.agentPrompt ?? '—'}
              {m.dataKind === 'real' ? '' : ' · synthetic cases'}
            </caption>
            <thead>
              <tr className="border-y border-border text-text-secondary">
                {['Arm', 'Median (p50)', 'p95', 'Slowest', 'Over 30 s', 'Runs counted', 'Left out'].map((h) => (
                  <th key={h} className="px-3 py-2 font-medium">
                    {h}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {m.arms.map((a) => (
                <tr key={a.id} className="border-b border-border tabular-nums last:border-b-0">
                  <td className="px-3 py-2 font-medium">{a.id}</td>
                  <td className="px-3 py-2">
                    {seconds(a.p50Ms)}
                    {range(a.p50CiLowMs, a.p50CiHighMs)}
                  </td>
                  <td className="px-3 py-2">
                    {seconds(a.p95Ms)}
                    {range(a.p95CiLowMs, a.p95CiHighMs)}
                  </td>
                  <td className="px-3 py-2">{seconds(a.maxMs)}</td>
                  <td className="px-3 py-2">{a.over30s ?? '—'}</td>
                  <td className="px-3 py-2">
                    {a.counted} of {a.runs}
                  </td>
                  <td className="px-3 py-2">
                    {a.leftOutWaited} waited, {a.leftOutError} failed
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ))}
    </section>
  )
}
