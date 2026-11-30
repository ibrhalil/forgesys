import type { Column } from './types';

/** (K-55 F6) Auto-render helper: extracts the string value for a column without `render`.
 *  In dev mode, warns once per column key when the key is absent from the row. */
const warnedCellKeys = new Set<string>();

export function cellText<T>(row: T, col: Column<T> | undefined): string {
  if (!col) return '';
  const value = (row as Record<string, unknown>)[col.key];
  if (import.meta.env.DEV && !col.render && !(col.key in (row as Record<string, unknown>))) {
    if (!warnedCellKeys.has(col.key)) {
      warnedCellKeys.add(col.key);
      console.warn(
        `[DataTable] Column key "${col.key}" is not a field on the row object. ` +
          `Composite/virtual columns must provide a render function.`,
      );
    }
  }
  return String(value ?? '');
}

/** A cell's content: the column's renderer, else its auto-rendered text. */
export function cellContent<T>(row: T, col: Column<T> | undefined) {
  return col?.render ? col.render(row) : cellText(row, col);
}
