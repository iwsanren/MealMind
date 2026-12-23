import type { DataKind } from '../../types/evaluation'

/** Shown for anything that is not explicitly real data: the numbers must never be read as real-world accuracy. */
export function DataBanner({ run }: { run: { dataKind: DataKind; dataNote: string } }) {
  if (run.dataKind === 'real') return null
  return (
    <div role="note" className="rounded border border-danger border-l-4 bg-danger-subtle p-4 text-[13px]">
      <div className="mb-1 font-semibold text-danger">
        {run.dataKind === 'synthetic' ? 'Synthetic data' : 'Origin of the data not stated'}
      </div>
      <p>{run.dataNote}</p>
    </div>
  )
}
