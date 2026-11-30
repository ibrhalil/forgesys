import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode, type UIEvent } from 'react';
import { LuChevronsUpDown, LuLayoutGrid, LuList, LuTable2 } from 'react-icons/lu';
import { cn } from '../../lib/cn';
import { useT } from '../../lib/i18n';
import type { IconType } from 'react-icons';
import {
  loadTablePreferences,
  saveTablePreferences,
  type TableViewMode,
} from '../../lib/tablePreferences';
import type { FilterCriteria, SavedViewPrefs, SortState } from '../../types';
import { useVirtualList } from '../../lib/useVirtualList';
import { useMediaQuery } from '../../lib/useMediaQuery';
import { Button } from './Button';
import { ColumnFilterButton } from './ColumnFilterButton';
import { ConfirmDialog } from './ConfirmDialog';
import { EmptyState } from './EmptyState';
import { FilterChips, RefreshStatusChip } from './FilterChips';
import { TablePagination } from './TablePagination';
import { MICRO_LABEL } from './styles';
import { CardGrid, CompactList } from './dataTable/RowViews';
import { SettingsMenu } from './dataTable/SettingsMenu';
import { SkeletonCards, SkeletonList, SkeletonTableRows, TableErrorState } from './dataTable/TableStates';
import { TableRow } from './dataTable/TableRow';
import type { BulkAction, Column, TableDensity } from './dataTable/types';
import { useAutoRefresh } from './dataTable/useAutoRefresh';

export type { TableViewMode };
export type { BulkAction, Column, TableDensity } from './dataTable/types';

/** Tailwind `md` breakpoint (768px) — below it tables render as cards. */
const NARROW_QUERY = '(max-width: 767px)';

interface DataTableProps<T> {
  columns: Column<T>[];
  data: T[];
  rowKey: (row: T) => string;
  /** First load (no data yet) — renders skeleton rows instead of a spinner. */
  loading?: boolean;
  /** Background refetch with rows on screen — keeps rows, shows the thin top bar. */
  fetching?: boolean;
  /** Truthy with no rows renders the error panel; precedence: error > empty. */
  error?: unknown;
  /** Retry handler for the error panel (TanStack `refetch`). */
  onRetry?: () => void;
  emptyMessage?: string;
  page: number;
  pageSize: number;
  totalElements: number;
  totalPages: number;
  onPageChange: (page: number) => void;
  /** Rows-per-page choices; omit (or omit {@link onPageSizeChange}) for fixed-size pages. */
  pageSizeOptions?: readonly number[];
  /** Called with the newly chosen rows-per-page value. Pages should reset to page 0. */
  onPageSizeChange?: (size: number) => void;
  /** Active sort (single-column). Omitted/undefined when the caller has no sorting. */
  sort?: SortState;
  /** Click handler on a sortable header — receives the column's `sortKey` and whether
   *  the click was additive (Shift) — multi-sort chains. */
  onSortChange?: (field: string, additive?: boolean) => void;
  /** Full multi-sort chain; drives the per-column order badges. */
  sorts?: SortState[];
  /** Row activation (click / Enter / Space, table mode) — opens the row-detail surface. */
  onRowClick?: (row: T) => void;
  /** Bulk operations over the selected rows; providing them enables the selection column (table mode). */
  bulkActions?: BulkAction<T>[];
  /** Active structured filter clauses (K-49) — omitted means no column renders a filter trigger. */
  filters?: FilterCriteria[];
  /** Called with the full clause list after a column filter is applied or cleared. */
  onFiltersChange?: (filters: FilterCriteria[]) => void;
  actions?: (row: T) => ReactNode;
  actionsHeader?: string;
  /** Filter/toolbar area rendered above the table — per-page search, selects, quick actions. */
  toolbar?: ReactNode;
  /** localStorage key persisting table preferences (hidden columns, density, viewMode). */
  storageKey?: string;
  /** Whether view customization is enabled; defaults to true when storageKey is provided. */
  customizableColumns?: boolean;
  /** Export handler; omitted renders the export options disabled ("Coming soon"). */
  onExport?: (format: 'csv' | 'excel' | 'pdf') => void;
  /** Manual refresh handler; omitted renders the refresh options disabled ("Coming soon"). */
  onRefresh?: () => void;
  /** Custom toolbar action buttons rendered alongside the table controls. */
  tableTools?: ReactNode;
  /** Supported view modes; more than one renders the view switcher toggle. */
  viewModes?: TableViewMode[];
  /** Controlled view mode; omitted = internal state persisted via storageKey. */
  viewMode?: TableViewMode;
  /** Called when the view mode changes. */
  onViewModeChange?: (mode: TableViewMode) => void;
  /** Custom 'card' renderer; omitted = structured auto-card from visible columns. */
  cardRender?: (row: T) => ReactNode;
  /** Custom 'list' renderer. */
  listRender?: (row: T) => ReactNode;
  /** Empty-state icon (defaults to EmptyState's generic folder). */
  emptyIcon?: IconType;
  /** Error-state icon (defaults to LuTriangleAlert). */
  errorIcon?: IconType;
  /**
   * External prefs snapshot (saved view, K-56 F3): applied whenever `nonce`
   * changes. Ephemeral by design — not written to localStorage; the user's own
   * stored preferences remain the reload baseline.
   */
  appliedPrefs?: { nonce: number; prefs: SavedViewPrefs } | null;
  /**
   * Virtualization (K-56 F2, table mode only): tbody renders a fixed-row-height
   * window inside the table's own vertical scroll container. Assumes single-line
   * uniform rows; card/list modes ignore this.
   */
  virtualized?: boolean;
  /** Uniform row height in px; defaults to the density-derived natural height. */
  rowHeight?: number;
  /** Max height of the internal vertical scroll container in px (default 480). */
  scrollHeight?: number;
}

export function DataTable<T>({
  columns,
  data,
  rowKey,
  loading = false,
  fetching = false,
  error,
  onRetry,
  emptyMessage,
  page,
  pageSize,
  totalElements,
  totalPages,
  onPageChange,
  pageSizeOptions,
  onPageSizeChange,
  sort,
  onSortChange,
  sorts,
  onRowClick,
  bulkActions,
  filters,
  onFiltersChange,
  actions,
  actionsHeader,
  toolbar,
  storageKey,
  customizableColumns = true,
  onExport,
  onRefresh,
  tableTools,
  viewModes,
  viewMode: controlledViewMode,
  onViewModeChange,
  cardRender,
  listRender,
  emptyIcon,
  errorIcon,
  virtualized = false,
  rowHeight,
  scrollHeight,
  appliedPrefs,
}: DataTableProps<T>) {
  const { t } = useT();

  const [hiddenColumns, setHiddenColumns] = useState<string[]>(() => {
    if (!storageKey) return [];
    return loadTablePreferences(storageKey).hiddenColumns ?? [];
  });
  const [density, setDensity] = useState<TableDensity>(() => {
    if (!storageKey) return 'normal';
    const pref = loadTablePreferences(storageKey).density;
    return (['compact', 'normal', 'relaxed'] as const).includes(pref as TableDensity) ? (pref as TableDensity) : 'normal';
  });
  const [internalViewMode, setInternalViewMode] = useState<TableViewMode>(() => {
    if (!storageKey) return viewModes?.[0] ?? 'table';
    return (loadTablePreferences(storageKey).viewMode as TableViewMode) ?? viewModes?.[0] ?? 'table';
  });

  // Clamp uncontrolled mode: a stale persisted mode not in viewModes falls back to viewModes[0].
  const resolvedViewMode =
    controlledViewMode ??
    (viewModes && !viewModes.includes(internalViewMode) ? viewModes[0] ?? 'table' : internalViewMode);
  // Below md a table only scrolls sideways — uncontrolled tables collapse into the auto-card
  // layout (unless the page restricted viewModes without 'card').
  const isNarrow = useMediaQuery(NARROW_QUERY);
  const activeViewMode: TableViewMode =
    controlledViewMode === undefined &&
    isNarrow &&
    resolvedViewMode === 'table' &&
    (!viewModes || viewModes.includes('card'))
      ? 'card'
      : resolvedViewMode;

  // Saved-view prefs application (K-56 F3): re-applied on every nonce change; the
  // effectiveHiddenColumns memo still enforces hideable:false + one-visible rules.
  const appliedPrefsNonce = useRef(-1);
  useEffect(() => {
    if (!appliedPrefs || appliedPrefs.nonce === appliedPrefsNonce.current) return;
    appliedPrefsNonce.current = appliedPrefs.nonce;
    setHiddenColumns(appliedPrefs.prefs.hiddenColumns ?? []);
    setDensity(appliedPrefs.prefs.density ?? 'normal');
  }, [appliedPrefs]);


  const effectiveHiddenColumns = useMemo(() => {
    const hideableCols = columns.filter((c) => c.hideable !== false);
    const validHidden = hiddenColumns.filter((k) => hideableCols.some((c) => c.key === k));
    const hasNonHideable = columns.some((c) => c.hideable === false);
    if (!hasNonHideable && validHidden.length >= hideableCols.length && hideableCols.length > 0) {
      return hideableCols.slice(0, -1).map((c) => c.key);
    }
    return validHidden;
  }, [columns, hiddenColumns]);

  const { refreshMs, remainingMs, changeInterval, refreshNow } = useAutoRefresh(onRefresh);

  const visibleColumns = useMemo(() => {
    return columns.filter((col) => !effectiveHiddenColumns.includes(col.key));
  }, [columns, effectiveHiddenColumns]);

  const colCount = visibleColumns.length + (actions ? 1 : 0) + (bulkActions?.length ? 1 : 0);

  // ── Row selection (K-55 F4): ephemeral by design — selection is bound to the
  //    current row-key set. Any data change that produces a DIFFERENT key set (page/
  //    filter/sort refetch with different rows) clears it. A same-key-set refetch
  //    (auto-refresh returning identical rows) preserves selection. Shift+Click ranges.
  const selectionEnabled = !!bulkActions?.length;
  const [selected, setSelected] = useState<Set<string>>(() => new Set());
  const [pendingConfirm, setPendingConfirm] = useState<{ action: BulkAction<T>; rows: T[] } | null>(null);
  const lastClickedIndex = useRef<number | null>(null);

  // A new page/filter result or leaving the table view drops the selection.
  const dataSignature = useMemo(() => data.map(rowKey).join('\u0000'), [data, rowKey]);
  const selectionScope = activeViewMode === 'table' ? dataSignature : null;
  const [selectedScope, setSelectedScope] = useState(selectionScope);
  if (selectedScope !== selectionScope) {
    setSelectedScope(selectionScope);
    if (selected.size > 0) setSelected(new Set());
  }
  useEffect(() => {
    lastClickedIndex.current = null;
  }, [selectionScope]);

  const selectedRows = useMemo(
    () => data.filter((row) => selected.has(rowKey(row))),
    [data, selected, rowKey],
  );

  const allSelected = selectionEnabled && data.length > 0 && selectedRows.length === data.length;
  const someSelected = selectionEnabled && selected.size > 0;

  const toggleRow = useCallback(
    (row: T, index: number, shiftKey: boolean) => {
      // Capture BEFORE enqueueing: React defers the updater to render time, after the
      // ref below has already been mutated to this click's index.
      const last = lastClickedIndex.current;
      setSelected((prev) => {
        const next = new Set(prev);
        if (shiftKey && last != null) {
          const [from, to] = [last, index].sort((a, b) => a - b);
          data.slice(from, to + 1).forEach((r) => next.add(rowKey(r)));
        } else if (next.has(rowKey(row))) {
          next.delete(rowKey(row));
        } else {
          next.add(rowKey(row));
        }
        return next;
      });
      lastClickedIndex.current = index;
    },
    [data, rowKey],
  );


  const toggleAll = () => {
    setSelected(() => (allSelected ? new Set() : new Set(data.map(rowKey))));
    lastClickedIndex.current = null;
  };

  const runBulkAction = (action: BulkAction<T>) => {
    if (action.confirm) {
      setPendingConfirm({ action, rows: selectedRows });
      return;
    }
    void action.run(selectedRows);
  };

  const skeletonRows = Math.min(Math.max(pageSize, 3), 8);
  const showSkeleton = loading && data.length === 0;
  const showError = !!error && !loading && data.length === 0;
  const showFetchingBar = fetching && !loading && data.length > 0;

  const isCustomizationEnabled = !!storageKey && customizableColumns;
  const hasActivePreferences =
    effectiveHiddenColumns.length > 0 || density !== 'normal' || (viewModes && activeViewMode !== (viewModes[0] ?? 'table'));

  const toggleColumnVisibility = (colKey: string) => {
    const isHidden = hiddenColumns.includes(colKey);
    let nextHidden: string[];
    if (isHidden) {
      nextHidden = hiddenColumns.filter((k) => k !== colKey);
    } else {
      if (visibleColumns.length <= 1) return; // Keep at least one column visible
      nextHidden = [...hiddenColumns, colKey];
    }
    setHiddenColumns(nextHidden);
    if (storageKey) {
      saveTablePreferences(storageKey, { hiddenColumns: nextHidden });
    }
  };

  const handleResetColumns = () => {
    setHiddenColumns([]);
    if (storageKey) {
      saveTablePreferences(storageKey, { hiddenColumns: [] });
    }
  };

  const handleDensityChange = (newDensity: TableDensity) => {
    setDensity(newDensity);
    if (storageKey) {
      saveTablePreferences(storageKey, { density: newDensity });
    }
  };

  const handleViewModeChange = (newMode: TableViewMode) => {
    // Controlled: parent is source of truth — no internal state / localStorage write.
    if (controlledViewMode !== undefined) {
      onViewModeChange?.(newMode);
      return;
    }
    setInternalViewMode(newMode);
    if (storageKey) {
      saveTablePreferences(storageKey, { viewMode: newMode });
    }
    onViewModeChange?.(newMode);
  };

  const sortable = (col: Column<T>): boolean => !!col.sortKey && !!onSortChange;

  const columnFilterEnabled = (col: Column<T>): boolean =>
    !!col.filter && filters !== undefined && !!onFiltersChange;
  const cardControlColumns = visibleColumns.filter((col) => sortable(col) || columnFilterEnabled(col));

  const activeFilterFor = (col: Column<T>): FilterCriteria | undefined =>
    filters?.find((f) => f.field === col.filter?.field);

  const handleFilterChange = (col: Column<T>, criteria: FilterCriteria | null) => {
    if (!col.filter) return;
    const rest = (filters ?? []).filter((f) => f.field !== col.filter!.field);
    onFiltersChange?.(criteria ? [...rest, criteria] : rest);
  };

  const headerContent = (col: Column<T>) => {
    const label =
      !sortable(col) ? (
        col.header
      ) : (
        (() => {
          // Use chain entry for this column (from sorts[] if provided, else fall back to sort).
          const chain = sorts ?? (sort ? [sort] : []);
          const chainEntry = chain.find((s) => s.field === col.sortKey);
          const chainIndex = chain.findIndex((s) => s.field === col.sortKey);
          const showsIndex = !!sorts && sorts.length > 1 && chainIndex >= 0;
          return (
            <button
              type="button"
              onClick={(e) => onSortChange?.(col.sortKey!, e.shiftKey)}
              className="group inline-flex items-center gap-1 uppercase tracking-wide transition-colors hover:text-main"
              title={col.header}
            >
              {col.header}
              {showsIndex && (
                <span className="text-[9px] font-semibold leading-none text-accent" aria-hidden>
                  {chainIndex + 1}
                </span>
              )}
              <span
                aria-hidden
                className={cn(
                  'leading-none',
                  chainEntry ? 'text-[10px] text-accent' : 'text-muted/50 group-hover:text-muted',
                )}
              >
                {chainEntry ? (
                  chainEntry.direction === 'asc' ? '▲' : '▼'
                ) : (
                  <LuChevronsUpDown className="h-3 w-3" />
                )}
              </span>
            </button>
          );
        })()
      );
    if (!columnFilterEnabled(col)) return label;
    return (
      <span className="inline-flex items-center gap-1">
        <ColumnFilterButton
          spec={col.filter!}
          header={col.header}
          active={activeFilterFor(col)}
          onChange={(criteria) => handleFilterChange(col, criteria)}
        />
        {label}
      </span>
    );
  };

  const ariaSort = (col: Column<T>): 'ascending' | 'descending' | undefined => {
    if (!sortable(col)) return undefined;
    // Check chain entry (covers both primary and secondary multi-sort columns).
    const chain = sorts ?? (sort ? [sort] : []);
    const chainEntry = chain.find((s) => s.field === col.sortKey);
    if (!chainEntry) return undefined;
    return chainEntry.direction === 'asc' ? 'ascending' : 'descending';
  };


  const thPadding =
    density === 'compact' ? 'px-3 py-2 text-[11px]' : density === 'relaxed' ? 'px-5 py-3.5 text-sm' : 'px-4 py-3 text-xs';
  const tdPadding =
    density === 'compact' ? 'px-3 py-2 text-xs' : density === 'relaxed' ? 'px-5 py-4 text-base' : 'px-4 py-3.5 text-sm';

  // ── Virtualization (K-56 F2): table mode only. Row height is forced on rendered
  //    rows so the window math matches the DOM exactly; viewport measurement reads
  //    the container's clientHeight (jsdom reports 0 — falls back to the configured
  //    max so tests stay deterministic without ResizeObserver).
  const virtualScrollMax = scrollHeight ?? 480;
  const effectiveRowHeight = rowHeight ?? (density === 'compact' ? 33 : density === 'relaxed' ? 57 : 49);
  const isVirtualized = virtualized && activeViewMode === 'table';
  const stickyTh = isVirtualized ? 'sticky top-0 z-20 border-b border-glass bg-bg' : '';

  const scrollContainerRef = useRef<HTMLDivElement | null>(null);
  const [vScrollTop, setVScrollTop] = useState(0);
  const [vViewport, setVViewport] = useState(0);

  const syncVirtualViewport = (el: HTMLElement) => {
    const next = el.clientHeight || virtualScrollMax;
    setVViewport((prev) => (prev === next ? prev : next));
  };

  const handleVirtualScroll = (e: UIEvent<HTMLDivElement>) => {
    setVScrollTop(e.currentTarget.scrollTop);
    syncVirtualViewport(e.currentTarget);
  };

  // Paging swaps the dataset — snap the window back to the top.
  const scrollScope = isVirtualized ? page : null;
  const [vScrollScope, setVScrollScope] = useState(scrollScope);
  if (vScrollScope !== scrollScope) {
    setVScrollScope(scrollScope);
    if (scrollScope !== null) setVScrollTop(0);
  }
  useEffect(() => {
    if (scrollScope !== null && scrollContainerRef.current) scrollContainerRef.current.scrollTop = 0;
  }, [scrollScope]);

  const vWindow = useVirtualList({
    itemCount: data.length,
    rowHeight: effectiveRowHeight,
    scrollTop: vScrollTop,
    viewportHeight: vViewport,
  });
  const windowedData = isVirtualized ? data.slice(vWindow.startIndex, vWindow.endIndex + 1) : data;
  const windowBaseIndex = isVirtualized ? vWindow.startIndex : 0;

  return (
    <div
      className="relative rounded-lg border border-glass bg-surface shadow-sm shadow-black/[0.03]"
      aria-busy={loading || fetching}
    >
      {showFetchingBar && (
        <div
          aria-hidden
          className="pointer-events-none absolute inset-x-0 top-0 z-20 h-0.5 animate-pulse rounded-t-lg bg-accent/50"
        />
      )}
      {(toolbar || isCustomizationEnabled || tableTools || (viewModes && viewModes.length > 1)) && (
        <div className="flex flex-wrap items-center justify-between gap-3 rounded-t-lg border-b border-glass bg-bg/40 px-4 py-2.5">
          <div className="flex flex-1 flex-wrap items-center gap-3">
            {toolbar}
          </div>

          <div className="flex items-center gap-2">
            {viewModes && viewModes.length > 1 && (
              <div
                className="flex items-center rounded-md border border-glass bg-bg/50 p-0.5"
                role="group"
                aria-label={t('table.viewMode')}
              >
                {viewModes.map((mode) => {
                  const isSelected = activeViewMode === mode;
                  const Icon = mode === 'table' ? LuTable2 : mode === 'card' ? LuLayoutGrid : LuList;
                  const label =
                    mode === 'table'
                      ? t('table.viewModeTable')
                      : mode === 'card'
                      ? t('table.viewModeCard')
                      : t('table.viewModeList');
                  return (
                    <button
                      key={mode}
                      type="button"
                      onClick={() => handleViewModeChange(mode)}
                      className={cn(
                        'flex h-7 items-center gap-1.5 rounded-md px-2 text-xs font-medium transition-colors',
                        isSelected
                          ? 'bg-surface font-semibold text-accent shadow-xs'
                          : 'text-muted hover:text-main',
                      )}
                      title={label}
                      aria-label={label}
                      aria-pressed={isSelected}
                    >
                      <Icon className="h-3.5 w-3.5" />
                      <span className="hidden sm:inline">{label}</span>
                    </button>
                  );
                })}
              </div>
            )}

            {tableTools}

            {isCustomizationEnabled && (
              <SettingsMenu
                columns={columns}
                hiddenColumns={effectiveHiddenColumns}
                onToggleColumn={toggleColumnVisibility}
                onResetColumns={handleResetColumns}
                density={density}
                onDensityChange={handleDensityChange}
                onExport={onExport}
                canRefresh={!!onRefresh}
                refreshMs={refreshMs}
                onRefreshIntervalChange={(ms) => {
                  changeInterval(ms);
                  if (ms > 0) onRefresh?.();
                }}
                onRefreshNow={refreshNow}
                hasActivePreferences={!!hasActivePreferences}
              />
            )}
          </div>
        </div>
      )}

      {/* Active-query chips row (K-55): removable filter chips + the auto-refresh
          status chip — renders while EITHER is live (filter-less refresh still shows). */}
      {((filters !== undefined && onFiltersChange && filters.length > 0) || refreshMs > 0) && (
        <div className="flex flex-wrap items-center gap-1.5 border-b border-glass px-4 py-2">
          {filters !== undefined && onFiltersChange && filters.length > 0 && (
            <FilterChips columns={columns} filters={filters} onFiltersChange={onFiltersChange} />
          )}
          {refreshMs > 0 && (
            <RefreshStatusChip intervalMs={refreshMs} remainingMs={remainingMs} onRefreshNow={refreshNow} />
          )}
        </div>
      )}

      {/* Render Mode 1: Cards Grid */}
      {activeViewMode === 'card' ? (
        <div className="p-4">
          {showSkeleton ? (
            <SkeletonCards rowCount={skeletonRows} />
          ) : showError ? (
            <TableErrorState onRetry={onRetry} icon={errorIcon} />
          ) : data.length === 0 ? (
            <EmptyState message={emptyMessage ?? t('table.noRecords')} icon={emptyIcon} />
          ) : (
            <>
            {/* No <thead> in card mode — the header controls (sort + column filter) move here. */}
            {cardControlColumns.length > 0 && (
              <div className={cn(MICRO_LABEL, 'mb-3 flex flex-wrap items-center gap-x-4 gap-y-2')}>
                {cardControlColumns.map((col) => (
                  <span key={col.key}>{headerContent(col)}</span>
                ))}
              </div>
            )}
            <CardGrid
              data={data}
              rowKey={rowKey}
              visibleColumns={visibleColumns}
              actions={actions}
              onRowClick={onRowClick}
              cardRender={cardRender}
            />
            </>
          )}
        </div>
      ) : activeViewMode === 'list' ? (
        /* Render Mode 2: Compact List */
        <div className="p-2">
          {showSkeleton ? (
            <SkeletonList rowCount={skeletonRows} />
          ) : showError ? (
            <TableErrorState onRetry={onRetry} icon={errorIcon} />
          ) : data.length === 0 ? (
            <EmptyState message={emptyMessage ?? t('table.noRecords')} icon={emptyIcon} />
          ) : (
            <CompactList
              data={data}
              rowKey={rowKey}
              visibleColumns={visibleColumns}
              actions={actions}
              listRender={listRender}
            />
          )}
        </div>
      ) : (
        /* Render Mode 3: Classic Table (Default) */
        <div
          ref={
            isVirtualized
              ? (el) => {
                  scrollContainerRef.current = el;
                  if (el) syncVirtualViewport(el);
                }
              : undefined
          }
          onScroll={isVirtualized ? handleVirtualScroll : undefined}
          className={isVirtualized ? 'overflow-auto' : 'overflow-x-auto'}
          style={isVirtualized ? { maxHeight: virtualScrollMax } : undefined}
        >
          <table className="w-full border-collapse">
            <thead>
              <tr className="border-b border-glass bg-bg/40">
                {selectionEnabled && (
                  <th className={cn(MICRO_LABEL, 'w-10', thPadding, stickyTh)}>
                    <input
                      type="checkbox"
                      aria-label={t('table.selectAll')}
                      checked={allSelected}
                      ref={(el) => {
                        if (el) el.indeterminate = someSelected && !allSelected;
                      }}
                      onChange={toggleAll}
                      className="accent-accent"
                    />
                  </th>
                )}
                {visibleColumns.map((col) => (
                  <th
                    key={col.key}
                    aria-sort={ariaSort(col)}
                    className={cn(
                      MICRO_LABEL,
                      'text-left',
                      thPadding,
                      stickyTh,
                      col.className,
                    )}
                  >
                    {headerContent(col)}
                  </th>
                ))}
                {actions && (
                  <th
                    className={cn(
                      MICRO_LABEL,
                      'text-right',
                      thPadding,
                      stickyTh,
                    )}
                  >
                    {actionsHeader}
                  </th>
                )}
              </tr>
            </thead>
            <tbody>
              {showSkeleton ? (
                <SkeletonTableRows colCount={colCount} rowCount={skeletonRows} cell={tdPadding} />
              ) : showError ? (
                <tr>
                  <td colSpan={colCount}>
                    <TableErrorState onRetry={onRetry} icon={errorIcon} />
                  </td>
                </tr>
              ) : data.length === 0 ? (
                <tr>
                  <td colSpan={colCount}>
                    <EmptyState message={emptyMessage ?? t('table.noRecords')} icon={emptyIcon} />
                  </td>
                </tr>
              ) : (
                <>
                  {isVirtualized && vWindow.offsetY > 0 && (
                    <tr aria-hidden style={{ height: vWindow.offsetY }} />
                  )}
                  {windowedData.map((row, i) => (
                    <TableRow
                      key={rowKey(row)}
                      row={row}
                      index={windowBaseIndex + i}
                      visibleColumns={visibleColumns}
                      actions={actions}
                      onRowClick={onRowClick}
                      tdPadding={tdPadding}
                      selectionEnabled={selectionEnabled}
                      isSelected={selected.has(rowKey(row))}
                      onToggleRow={toggleRow}
                      virtualRowHeight={isVirtualized ? effectiveRowHeight : undefined}
                    />
                  ))}
                  {isVirtualized && vWindow.bottomOffset > 0 && (
                    <tr aria-hidden style={{ height: vWindow.bottomOffset }} />
                  )}
                </>
              )}
            </tbody>
          </table>
        </div>
      )}

      {selectionEnabled && someSelected && (
        <div
          role="toolbar"
          aria-label={t('table.bulkActions')}
          className="flex flex-wrap items-center gap-3 border-t border-glass bg-accent/[0.04] px-4 py-2.5"
        >
          <span className="text-xs font-medium text-accent">
            {t('table.selectedCount', { count: selected.size })}
          </span>
          <div className="flex flex-wrap gap-2">
            {bulkActions!.map((action) => (
              <Button
                key={action.key}
                size="sm"
                variant={action.danger ? 'danger' : 'secondary'}
                onClick={() => runBulkAction(action)}
              >
                {action.label}
              </Button>
            ))}
          </div>
          <button
            type="button"
            onClick={() => setSelected(new Set())}
            className="ml-auto text-xs text-muted transition-colors hover:text-main hover:underline focus:outline-none focus-visible:ring-2 focus-visible:ring-accent/60"
          >
            {t('table.clearSelection')}
          </button>
        </div>
      )}

      <TablePagination
        page={page}
        pageSize={pageSize}
        totalElements={totalElements}
        totalPages={totalPages}
        onPageChange={onPageChange}
        pageSizeOptions={pageSizeOptions}
        onPageSizeChange={onPageSizeChange}
      />

      {pendingConfirm && (
        <ConfirmDialog
          open
          title={pendingConfirm.action.confirm!.title}
          message={pendingConfirm.action.confirm!.message}
          danger={pendingConfirm.action.danger}
          onConfirm={() => {
            const pendingKeys = new Set(pendingConfirm.rows.map(rowKey));
            const freshRows = data.filter((row) => pendingKeys.has(rowKey(row)));
            if (freshRows.length > 0) {
              void pendingConfirm.action.run(freshRows);
            }
            setPendingConfirm(null);
          }}
          onClose={() => setPendingConfirm(null)}
        />
      )}
    </div>
  );
}
