import type { ReactNode } from 'react';
import type { ColumnFilterSpec } from '../ColumnFilterButton';

export interface Column<T> {
  /**
   * Unique column identifier. For auto-render (no `render`), this must be a field present
   * on the row object. Composite/virtual columns (key is not a row field) MUST provide
   * `render` — see RecordTable's dynamic property columns.
   */
  key: string;
  header: string;
  render?: (row: T) => ReactNode;
  className?: string;
  /**
   * Backend field this column sorts by; distinct from `key` on composite columns
   * (users "name" sorts by `email`). Must be in the feature's sort whitelist or the
   * request 400s.
   */
  sortKey?: string;
  /** Structured column filter (K-49) — renders a popover when the table receives `filters`/`onFiltersChange`. */
  filter?: ColumnFilterSpec;
  /** Whether the user can hide this column (default true; false for essential primary columns). */
  hideable?: boolean;
}

export type TableDensity = 'compact' | 'normal' | 'relaxed';

/** A bulk-bar action over the currently selected rows (K-55 F4). */
export interface BulkAction<T> {
  key: string;
  label: string;
  danger?: boolean;
  /** Present → a ConfirmDialog guards the run (destructive actions). */
  confirm?: { title: string; message: string };
  run: (rows: T[]) => void | Promise<void>;
}

/** Row content shared by the table, card and list modes. */
export interface RowRendering<T> {
  rowKey: (row: T) => string;
  visibleColumns: Column<T>[];
  actions?: (row: T) => ReactNode;
  onRowClick?: (row: T) => void;
}
