/*
 * Programmer: Michael Soto
 * Date: 2026-12-05
 * Version: 0.7.0
 * Intent: The list of clips, newest first.
 * Decision: A real table, because the columns are the same facts compared down the page.
 *           The title is a button, so the row opens with a keyboard and a screen reader
 *           hears one clear name; clicking anywhere else on the row does the same for a
 *           mouse. On a narrow screen the stylesheet turns each row into a two-line card
 *           instead of hiding columns.
 */
import { formatDuration, formatExact, formatRelative } from '../format';
import type { Clip } from '../types';
import { StatusPill } from './StatusPill';

interface Props {
  clips: Clip[];
  /** The clip whose details are open, if any. */
  selectedId: string | undefined;
  /** Called when a clip is opened. */
  onSelect: (clip: Clip) => void;
  /** The current time, so ages are testable. */
  now: Date;
}

/**
 * Renders the table.
 *
 * @param props see Props
 * @returns the table
 */
export function ClipTable({ clips, selectedId, onSelect, now }: Props) {
  return (
    <table className="clips">
      <thead>
        <tr>
          <th scope="col">Clip</th>
          <th scope="col">Sport</th>
          <th scope="col" className="clips__num">Length</th>
          <th scope="col">Status</th>
          <th scope="col" className="clips__num">Updated</th>
        </tr>
      </thead>
      <tbody>
        {clips.map((clip) => {
          const selected = clip.id === selectedId;
          return (
            <tr
              key={clip.id}
              className={selected ? 'clips__row is-selected' : 'clips__row'}
              onClick={() => onSelect(clip)}
            >
              <td className="clips__title">
                <button
                  type="button"
                  data-clip-id={clip.id}
                  aria-pressed={selected}
                  onClick={(e) => {
                    e.stopPropagation();
                    onSelect(clip);
                  }}
                >
                  {clip.title}
                </button>
                {clip.event && <span className="clips__event">{clip.event}</span>}
              </td>
              <td className="clips__sport">{clip.sport}</td>
              <td className="clips__num clips__mono">{formatDuration(clip.durationSeconds)}</td>
              <td className="clips__status">
                <StatusPill status={clip.status} />
              </td>
              <td className="clips__num clips__mono" title={formatExact(clip.updatedAt)}>
                {formatRelative(clip.updatedAt, now)}
              </td>
            </tr>
          );
        })}
      </tbody>
    </table>
  );
}
