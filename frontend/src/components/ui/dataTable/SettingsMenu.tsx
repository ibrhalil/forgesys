import { useEffect, useRef, useState } from 'react';
import type { IconType } from 'react-icons';
import { LuColumns3, LuDownload, LuRefreshCw, LuRows3, LuSlidersHorizontal } from 'react-icons/lu';
import { cn } from '../../../lib/cn';
import { useT, type MessageKey } from '../../../lib/i18n';
import { Badge } from '../Badge';
import type { Column, TableDensity } from './types';

type SettingsTab = 'columns' | 'density' | 'export' | 'refresh';

const TABS: { tab: SettingsTab; icon: IconType; label: MessageKey }[] = [
  { tab: 'columns', icon: LuColumns3, label: 'table.columns' },
  { tab: 'density', icon: LuRows3, label: 'table.density' },
  { tab: 'export', icon: LuDownload, label: 'table.export' },
  { tab: 'refresh', icon: LuRefreshCw, label: 'table.autoRefresh' },
];

const OPTION_ROW = 'flex w-full items-center justify-between rounded-md border border-glass px-2.5 py-1.5 text-xs transition-colors';

interface SettingsMenuProps<T> {
  columns: Column<T>[];
  hiddenColumns: string[];
  onToggleColumn: (colKey: string) => void;
  onResetColumns: () => void;
  density: TableDensity;
  onDensityChange: (density: TableDensity) => void;
  /** Omitted renders the export options disabled ("Coming soon"). */
  onExport?: (format: 'csv' | 'excel' | 'pdf') => void;
  /** Whether a refresh handler exists; false renders the refresh options disabled. */
  canRefresh: boolean;
  refreshMs: number;
  onRefreshIntervalChange: (ms: number) => void;
  onRefreshNow: () => void;
  /** Dot on the trigger: some preference differs from the defaults. */
  hasActivePreferences: boolean;
}

/** Table settings popover (columns, density, export, auto-refresh); closes on outside click / Escape. */
export function SettingsMenu<T>({
  columns,
  hiddenColumns,
  onToggleColumn,
  onResetColumns,
  density,
  onDensityChange,
  onExport,
  canRefresh,
  refreshMs,
  onRefreshIntervalChange,
  onRefreshNow,
  hasActivePreferences,
}: SettingsMenuProps<T>) {
  const { t } = useT();
  const [open, setOpen] = useState(false);
  const [activeTab, setActiveTab] = useState<SettingsTab>('columns');
  const menuRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (!open) return;

    const onPointerDown = (e: MouseEvent | TouchEvent) => {
      const target = e.target as Node;
      if (menuRef.current && !menuRef.current.contains(target)) {
        setOpen(false);
      }
    };
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        setOpen(false);
      }
    };

    document.addEventListener('mousedown', onPointerDown);
    document.addEventListener('touchstart', onPointerDown);
    document.addEventListener('keydown', onKeyDown);
    return () => {
      document.removeEventListener('mousedown', onPointerDown);
      document.removeEventListener('touchstart', onPointerDown);
      document.removeEventListener('keydown', onKeyDown);
    };
  }, [open]);

  return (
    <div className="relative" ref={menuRef}>
      <button
        type="button"
        onClick={() => setOpen((v) => !v)}
        className={cn(
          'relative inline-flex h-8 w-8 items-center justify-center rounded-lg border border-glass bg-surface text-muted transition-colors hover:border-accent/40 hover:bg-accent/5 hover:text-main focus:outline-none focus-visible:ring-2 focus-visible:ring-accent/60',
          open && 'border-accent/50 bg-accent/5 text-accent',
        )}
        title={t('table.settings')}
        aria-label={t('table.settings')}
        aria-expanded={open}
      >
        <LuSlidersHorizontal className="h-4 w-4" />
        {hasActivePreferences && (
          <span className="absolute -right-0.5 -top-0.5 h-2 w-2 rounded-full bg-accent ring-2 ring-surface" />
        )}
      </button>

      {open && (
        <div className="absolute right-0 top-full z-60 mt-1.5 w-72 overflow-hidden rounded-lg border border-glass bg-surface shadow-lg shadow-black/10">
          <div className="flex border-b border-glass bg-bg/30 p-1">
            {TABS.map(({ tab, icon: Icon, label }) => (
              <button
                key={tab}
                type="button"
                onClick={() => setActiveTab(tab)}
                className={cn(
                  'flex flex-1 items-center justify-center gap-1.5 rounded-lg py-1.5 text-xs font-medium transition-colors',
                  activeTab === tab ? 'bg-surface text-accent shadow-xs' : 'text-muted hover:text-main',
                )}
                title={t(label)}
              >
                <Icon className="h-3.5 w-3.5" />
                <span>{t(label)}</span>
              </button>
            ))}
          </div>

          <div className="p-3">
            {activeTab === 'columns' && (
              <div className="space-y-3">
                <div className="flex items-center justify-between border-b border-glass pb-1.5">
                  <span className="text-xs font-semibold text-main">{t('table.customizeColumns')}</span>
                  {hiddenColumns.length > 0 && (
                    <button
                      type="button"
                      onClick={onResetColumns}
                      className="text-[11px] font-medium text-accent hover:underline"
                    >
                      {t('table.resetColumns')}
                    </button>
                  )}
                </div>

                <div className="max-h-48 space-y-1 overflow-y-auto pr-1">
                  {columns.map((col) => {
                    const isHideable = col.hideable !== false;
                    const isChecked = !hiddenColumns.includes(col.key);

                    return (
                      <label
                        key={col.key}
                        className={cn(
                          'flex select-none items-center justify-between gap-2 rounded-md px-2 py-1 text-xs transition-colors',
                          isHideable ? 'cursor-pointer hover:bg-main/5' : 'cursor-not-allowed opacity-60',
                        )}
                      >
                        <div className="flex min-w-0 items-center gap-2">
                          <input
                            type="checkbox"
                            checked={isChecked}
                            disabled={!isHideable}
                            onChange={() => isHideable && onToggleColumn(col.key)}
                            className="accent-accent"
                          />
                          <span className="truncate text-main">{col.header}</span>
                        </div>

                        {!isHideable && (
                          <Badge tone="muted" className="shrink-0 text-[10px]">
                            {t('table.primary')}
                          </Badge>
                        )}
                      </label>
                    );
                  })}
                </div>
              </div>
            )}

            {activeTab === 'density' && (
              <div className="space-y-2">
                <span className="mb-1 block text-xs font-semibold text-main">{t('table.density')}</span>
                {(
                  [
                    { mode: 'compact', label: t('table.densityCompact') },
                    { mode: 'normal', label: t('table.densityNormal') },
                    { mode: 'relaxed', label: t('table.densityRelaxed') },
                  ] as const
                ).map((item) => (
                  <button
                    key={item.mode}
                    type="button"
                    onClick={() => onDensityChange(item.mode)}
                    className={cn(
                      OPTION_ROW,
                      density === item.mode
                        ? 'border-accent/40 bg-accent/10 font-semibold text-accent'
                        : 'bg-surface text-main hover:bg-main/5',
                    )}
                  >
                    <span>{item.label}</span>
                    {density === item.mode && <span className="h-1.5 w-1.5 rounded-full bg-accent" />}
                  </button>
                ))}
              </div>
            )}

            {activeTab === 'export' && (
              <div className="space-y-2">
                <span className="mb-1 block text-xs font-semibold text-main">{t('table.export')}</span>
                {(
                  [
                    { format: 'csv', label: t('table.exportCsv') },
                    { format: 'excel', label: t('table.exportExcel') },
                    { format: 'pdf', label: t('table.exportPdf') },
                  ] as const
                ).map((item) => (
                  <button
                    key={item.format}
                    type="button"
                    disabled={!onExport}
                    onClick={() => onExport?.(item.format)}
                    className={cn(
                      OPTION_ROW,
                      onExport
                        ? 'bg-surface text-main hover:border-accent/40 hover:bg-accent/5'
                        : 'cursor-not-allowed bg-bg/30 text-muted opacity-70',
                    )}
                  >
                    <span>{item.label}</span>
                    {!onExport && <Badge tone="muted">{t('table.comingSoon')}</Badge>}
                  </button>
                ))}
              </div>
            )}

            {activeTab === 'refresh' && (
              <div className="space-y-2">
                <span className="mb-1 block text-xs font-semibold text-main">{t('table.autoRefresh')}</span>
                <button
                  type="button"
                  disabled={!canRefresh}
                  onClick={onRefreshNow}
                  className={cn(
                    OPTION_ROW,
                    canRefresh
                      ? 'bg-surface text-main hover:border-accent/40 hover:bg-accent/5'
                      : 'cursor-not-allowed bg-bg/30 text-muted opacity-70',
                  )}
                >
                  <span>{t('table.refreshNow')}</span>
                  <LuRefreshCw className="h-3 w-3" aria-hidden />
                </button>
                {(
                  [
                    { interval: 0, label: t('table.refreshOff') },
                    { interval: 30_000, label: '30s' },
                    { interval: 60_000, label: '1m' },
                    { interval: 300_000, label: '5m' },
                  ] as const
                ).map((item) => (
                  <button
                    key={item.interval}
                    type="button"
                    disabled={!canRefresh}
                    aria-pressed={refreshMs === item.interval}
                    onClick={() => onRefreshIntervalChange(item.interval)}
                    className={cn(
                      'flex w-full items-center justify-between rounded-md border px-2.5 py-1.5 text-xs transition-colors',
                      !canRefresh
                        ? 'cursor-not-allowed border-glass bg-bg/30 text-muted opacity-70'
                        : refreshMs === item.interval
                          ? 'border-accent/40 bg-accent/10 font-semibold text-accent'
                          : 'border-glass bg-surface text-main hover:border-accent/40 hover:bg-accent/5',
                    )}
                  >
                    <span>{item.label}</span>
                    {refreshMs === item.interval && <span className="h-1.5 w-1.5 rounded-full bg-accent" />}
                  </button>
                ))}
              </div>
            )}
          </div>
        </div>
      )}
    </div>
  );
}
