import type { FilterOperator } from '../types';

/** Operators that carry no value (IS_NULL / IS_NOT_NULL). */
export const operatorNeedsNoValue = (op: FilterOperator): boolean => op === 'IS_NULL' || op === 'IS_NOT_NULL';
