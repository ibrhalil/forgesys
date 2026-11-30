import type { IconType } from 'react-icons';
import { LuRotateCw, LuTriangleAlert } from 'react-icons/lu';
import { useT } from '../../../lib/i18n';
import { Button } from '../Button';

/** First-load error panel (K-55 step 1): retry re-runs the query; precedence error > empty. */
export function TableErrorState({ onRetry, icon: Icon = LuTriangleAlert }: { onRetry?: () => void; icon?: IconType }) {
  const { t } = useT();
  return (
    <div role="alert" className="flex flex-col items-center justify-center gap-3 py-16 text-center">
      <Icon size={40} strokeWidth={1.5} className="text-danger/60" aria-hidden />
      <div>
        <p className="text-sm font-medium text-main">{t('table.errorTitle')}</p>
        <p className="mt-1 text-xs text-muted">{t('table.errorHint')}</p>
      </div>
      {onRetry && (
        <Button size="sm" variant="secondary" onClick={onRetry}>
          <LuRotateCw className="h-3.5 w-3.5" aria-hidden />
          {t('table.retry')}
        </Button>
      )}
    </div>
  );
}

/** Skeleton first-load states (K-55 step 1) — deterministic widths, never Math.random. */

export function SkeletonTableRows({ colCount, rowCount, cell }: { colCount: number; rowCount: number; cell: string }) {
  return (
    <>
      {Array.from({ length: rowCount }).map((_, r) => (
        <tr key={r} className="border-b border-glass/60 last:border-0">
          {Array.from({ length: colCount }).map((_, c) => (
            <td key={c} className={cell}>
              <div className="h-4 animate-pulse rounded bg-main/10" style={{ width: `${56 + ((r * 7 + c * 13) % 40)}%` }} />
            </td>
          ))}
        </tr>
      ))}
    </>
  );
}

export function SkeletonCards({ rowCount }: { rowCount: number }) {
  return (
    <div className="grid grid-cols-1 gap-4 md:grid-cols-2 lg:grid-cols-3">
      {Array.from({ length: rowCount }).map((_, i) => (
        <div key={i} className="rounded-lg border border-glass bg-surface p-4 shadow-sm">
          <div className="h-4 w-1/2 animate-pulse rounded bg-main/10" />
          <div className="mt-4 space-y-2">
            <div className="h-3 w-full animate-pulse rounded bg-main/5" />
            <div className="h-3 w-4/5 animate-pulse rounded bg-main/5" />
            <div className="h-3 w-2/3 animate-pulse rounded bg-main/5" />
          </div>
        </div>
      ))}
    </div>
  );
}

export function SkeletonList({ rowCount }: { rowCount: number }) {
  return (
    <div className="divide-y divide-glass/60">
      {Array.from({ length: rowCount }).map((_, i) => (
        <div key={i} className="flex items-center gap-4 p-3">
          <div className="h-4 w-40 animate-pulse rounded bg-main/10" />
          <div className="h-3 flex-1 animate-pulse rounded bg-main/5" />
        </div>
      ))}
    </div>
  );
}
