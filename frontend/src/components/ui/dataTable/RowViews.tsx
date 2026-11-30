import type { ReactNode } from 'react';
import { cn } from '../../../lib/cn';
import { cellContent } from './cellText';
import type { RowRendering } from './types';

interface CardGridProps<T> extends RowRendering<T> {
  data: T[];
  /** Custom card; omitted = structured auto-card from the visible columns. */
  cardRender?: (row: T) => ReactNode;
}

/** 'card' view mode: a responsive grid; the first visible column is the card title. */
export function CardGrid<T>({ data, rowKey, visibleColumns, actions, onRowClick, cardRender }: CardGridProps<T>) {
  return (
    <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4">
      {data.map((row) => (
        <div
          key={rowKey(row)}
          onClick={onRowClick ? () => onRowClick(row) : undefined}
          onKeyDown={
            onRowClick
              ? (e) => {
                  if (e.target === e.currentTarget && (e.key === 'Enter' || e.key === ' ')) {
                    e.preventDefault();
                    onRowClick(row);
                  }
                }
              : undefined
          }
          tabIndex={onRowClick ? 0 : undefined}
          className={cn(
            'rounded-lg border border-glass bg-surface p-4 shadow-sm hover:border-accent/30 transition-all flex flex-col justify-between',
            onRowClick && 'cursor-pointer focus:outline-none focus-visible:ring-2 focus-visible:ring-accent/60',
          )}
        >
          {cardRender ? (
            cardRender(row)
          ) : (
            <div className="space-y-3">
              <div className="flex items-start justify-between gap-2 border-b border-glass pb-2.5">
                <div className="min-w-0 font-semibold text-main text-sm truncate">
                  {cellContent(row, visibleColumns[0])}
                </div>
                {actions && <div className="shrink-0">{actions(row)}</div>}
              </div>

              <div className="space-y-1.5 text-xs">
                {visibleColumns.slice(1).map((col) => (
                  <div key={col.key} className="flex items-center justify-between gap-2">
                    <span className="text-muted/70">{col.header}:</span>
                    <span className="text-main font-medium truncate">{cellContent(row, col)}</span>
                  </div>
                ))}
              </div>
            </div>
          )}
        </div>
      ))}
    </div>
  );
}

interface CompactListProps<T> extends Omit<RowRendering<T>, 'onRowClick'> {
  data: T[];
  listRender?: (row: T) => ReactNode;
}

/** 'list' view mode: one compact line per row. */
export function CompactList<T>({ data, rowKey, visibleColumns, actions, listRender }: CompactListProps<T>) {
  return (
    <div className="divide-y divide-glass/60">
      {data.map((row) => (
        <div
          key={rowKey(row)}
          className="p-3 flex items-center justify-between gap-4 hover:bg-accent/[0.03] transition-colors rounded-lg"
        >
          {listRender ? (
            listRender(row)
          ) : (
            <>
              <div className="flex flex-1 items-center gap-4 min-w-0 flex-wrap">
                {visibleColumns.map((col, idx) => (
                  <div
                    key={col.key}
                    className={idx === 0 ? 'min-w-[160px] font-semibold text-main text-sm' : 'text-xs text-muted'}
                  >
                    {cellContent(row, col)}
                  </div>
                ))}
              </div>
              {actions && <div className="shrink-0">{actions(row)}</div>}
            </>
          )}
        </div>
      ))}
    </div>
  );
}
