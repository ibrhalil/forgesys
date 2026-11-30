import React from 'react';
import { cn } from '../../../lib/cn';
import { useT } from '../../../lib/i18n';
import { cellContent } from './cellText';
import type { RowRendering } from './types';

interface TableRowProps<T> extends Omit<RowRendering<T>, 'rowKey'> {
  row: T;
  index: number;
  tdPadding: string;
  selectionEnabled: boolean;
  isSelected: boolean;
  onToggleRow: (row: T, index: number, shiftKey: boolean) => void;
  virtualRowHeight?: number;
}

/** (K-55 F7) Memoized classic-table row — prevents full-table re-renders on auto-refresh
 *  countdown ticks and individual selection toggles. Props use stable primitives so the
 *  memo comparison is cheap. */
export const TableRow = React.memo(function TableRow<T>({
  row,
  index,
  visibleColumns,
  actions,
  onRowClick,
  tdPadding,
  selectionEnabled,
  isSelected,
  onToggleRow,
  virtualRowHeight,
}: TableRowProps<T>) {
  const { t } = useT();
  return (
    <tr
      style={virtualRowHeight ? { height: virtualRowHeight } : undefined}
      onClick={onRowClick ? () => onRowClick(row) : undefined}
      onKeyDown={
        onRowClick
          ? (e) => {
              if (e.key === 'Enter' || e.key === ' ') {
                e.preventDefault();
                onRowClick(row);
              }
            }
          : undefined
      }
      tabIndex={onRowClick ? 0 : undefined}
      className={cn(
        'border-b border-glass/60 transition-colors last:border-0 focus:outline-none focus-visible:bg-accent/[0.06]',
        onRowClick ? 'cursor-pointer hover:bg-accent/[0.06]' : 'hover:bg-accent/[0.04]',
      )}
    >
      {selectionEnabled && (
        <td className={tdPadding} onClick={(e) => e.stopPropagation()}>
          <input
            type="checkbox"
            aria-label={t('table.selectRow')}
            checked={isSelected}
            onClick={(e) => onToggleRow(row, index, e.shiftKey)}
            onChange={() => undefined}
            className="accent-accent"
          />
        </td>
      )}
      {visibleColumns.map((col) => (
        <td key={col.key} className={cn('text-main', tdPadding, col.className)}>
          {cellContent(row, col)}
        </td>
      ))}
      {actions && (
        <td className={cn('text-right', tdPadding)} onClick={(e) => e.stopPropagation()}>
          {actions(row)}
        </td>
      )}
    </tr>
  );
}) as <T>(props: TableRowProps<T>) => React.ReactElement;
