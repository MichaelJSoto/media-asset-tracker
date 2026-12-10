/*
 * Programmer: Michael Soto
 * Date: 2026-12-05
 * Version: 0.7.0
 * Intent: Shows a clip's status as a small colored label.
 * Decision: The color only repeats what the word already says, so the status still reads
 *           for someone who cannot tell the colors apart. The word is the status's own
 *           color on a faint wash of it, never gray text on a colored fill.
 */
import { statusLabel } from '../format';
import type { ClipStatus } from '../types';

/**
 * Renders the label.
 *
 * @param props.status the status to show
 * @returns the label
 */
export function StatusPill({ status }: { status: ClipStatus }) {
  return (
    <span className={`pill pill--${status}`}>
      <span className="pill__dot" aria-hidden="true" />
      {statusLabel(status)}
    </span>
  );
}
