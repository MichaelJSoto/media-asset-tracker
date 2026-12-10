/*
 * Programmer: Michael Soto
 * Date: 2026-12-05
 * Version: 0.7.0
 * Intent: The row of status buttons, each with how many clips it holds.
 * Decision: Toggle buttons with aria-pressed rather than tabs, because they filter one
 *           list instead of switching between panels. A count shows a dash until it has
 *           loaded, so a zero always means zero.
 */
import type { StatusCounts } from '../api';
import { statusLabel } from '../format';
import { STATUSES } from '../types';
import type { ClipStatus } from '../types';

interface Props {
  /** The status shown now, or undefined for all. */
  value: ClipStatus | undefined;
  /** The counts, once loaded. */
  counts: StatusCounts | undefined;
  /** Called with the status picked, or undefined for all. */
  onChange: (status: ClipStatus | undefined) => void;
}

/**
 * Renders the buttons.
 *
 * @param props see Props
 * @returns the filter row
 */
export function StatusFilter({ value, counts, onChange }: Props) {
  const options: { key: ClipStatus | 'all'; label: string }[] = [
    { key: 'all', label: 'All' },
    ...STATUSES.map((status) => ({ key: status, label: statusLabel(status) })),
  ];
  return (
    <div className="filter" role="group" aria-label="Filter by status">
      {options.map(({ key, label }) => {
        const pressed = key === 'all' ? value === undefined : value === key;
        return (
          <button
            key={key}
            type="button"
            className={`filter__option filter__option--${key}`}
            aria-pressed={pressed}
            onClick={() => onChange(key === 'all' ? undefined : key)}
          >
            <span className="filter__label">{label}</span>
            <span className="filter__count">{counts ? counts[key] : '-'}</span>
          </button>
        );
      })}
    </div>
  );
}
