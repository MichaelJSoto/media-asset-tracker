/*
 * Programmer: Michael Soto
 * Date: 2026-12-05
 * Version: 0.7.0
 * Intent: Everything about one clip: its details, every status change, the moves it can
 *         make next and, once published, where it was sent.
 * Decision: History comes from asset-api and deliveries from distribution-service, read
 *           separately, so one service being down hides only its own part. Deliveries
 *           are only asked for once a clip is published, because before that there are
 *           none. Both reload when the clip changes or the page refreshes, so a delivery
 *           that is being retried updates while the panel is open. The panel's heading
 *           takes focus when it opens, so a keyboard or screen reader user lands on it.
 */
import { useEffect, useId, useRef, useState } from 'react';
import type { TrackerApi } from '../api';
import { formatDuration, formatExact, statusLabel } from '../format';
import type { Clip, Delivery, DeliveryStatus, StatusChange } from '../types';
import { StatusPill } from './StatusPill';

/** A read that is loading, done or failed. */
type Load<T> = { state: 'loading' } | { state: 'done'; value: T } | { state: 'failed'; message: string };

const DELIVERY_LABEL: Record<DeliveryStatus, string> = {
  SENT: 'Sent',
  FAILED: 'Retrying',
  DEAD_LETTERED: 'Dead-lettered',
};

interface Props {
  api: TrackerApi;
  clip: Clip;
  /** Goes up by one on every automatic refresh. */
  refreshTick: number;
  onClose: () => void;
}

/**
 * Reads one thing for the panel and keeps the last good answer while it reloads.
 *
 * @param read the read to run, or undefined to skip it
 * @param key  a value that changes whenever the read should run again
 * @returns its state, or undefined when there is nothing to read
 */
function useLoad<T>(read: (() => Promise<T>) | undefined, key: string): Load<T> | undefined {
  const [load, setLoad] = useState<Load<T>>();
  const readRef = useRef(read);
  useEffect(() => {
    readRef.current = read;
  });
  const active = read !== undefined;
  useEffect(() => {
    const run = readRef.current;
    if (!run) return;
    let current = true;
    run().then(
      (value) => current && setLoad({ state: 'done', value }),
      (error: unknown) =>
        current && setLoad({ state: 'failed', message: error instanceof Error ? error.message : String(error) }),
    );
    return () => {
      current = false;
    };
  }, [key, active]);
  if (!active) return undefined;
  return load ?? { state: 'loading' };
}

/**
 * Renders the panel.
 *
 * @param props see Props
 * @returns the panel
 */
export function ClipDetail({ api, clip, refreshTick, onClose }: Props) {
  const headingId = useId();
  const heading = useRef<HTMLHeadingElement>(null);
  const published = clip.status === 'published';

  const reloadKey = `${clip.id}|${clip.updatedAt}|${refreshTick}`;
  const history = useLoad<StatusChange[]>(() => api.history(clip.id), reloadKey);
  const deliveries = useLoad<Delivery[]>(published ? () => api.deliveries(clip.id) : undefined, reloadKey);

  useEffect(() => {
    heading.current?.focus();
  }, [clip.id]);

  return (
    <section className="detail" aria-labelledby={headingId}>
      <div className="detail__head">
        <h2 id={headingId} ref={heading} tabIndex={-1}>
          {clip.title}
        </h2>
        <button type="button" className="detail__close" aria-label="Close details" onClick={onClose}>
          <svg viewBox="0 0 16 16" width="16" height="16" aria-hidden="true">
            <path d="M3 3l10 10M13 3L3 13" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" />
          </svg>
        </button>
      </div>

      <div className="detail__status">
        <StatusPill status={clip.status} />
        {clip.failureReason && <p className="detail__reason">{clip.failureReason}</p>}
      </div>

      <dl className="detail__facts">
        <div>
          <dt>Sport</dt>
          <dd>{clip.sport}</dd>
        </div>
        {clip.event && (
          <div>
            <dt>Event</dt>
            <dd>{clip.event}</dd>
          </div>
        )}
        <div>
          <dt>Length</dt>
          <dd className="mono">{formatDuration(clip.durationSeconds)}</dd>
        </div>
        <div>
          <dt>Source</dt>
          <dd className="mono">{clip.source}</dd>
        </div>
        <div>
          <dt>Can move to</dt>
          <dd>
            {clip.allowedTransitions.length
              ? clip.allowedTransitions.map(statusLabel).join(', ')
              : 'Final status'}
          </dd>
        </div>
        <div>
          <dt>Clip id</dt>
          <dd className="mono detail__id">{clip.id}</dd>
        </div>
      </dl>

      <h3 className="detail__subhead" id={`${headingId}-history`}>
        Status history
      </h3>
      {history?.state === 'failed' && <p className="detail__error">{history.message}</p>}
      {history?.state === 'loading' && <p className="detail__muted">Loading…</p>}
      {history?.state === 'done' && (
        <ol className="timeline" aria-labelledby={`${headingId}-history`}>
          {history.value.map((change, i) => (
            <li key={`${change.to}-${change.at}-${i}`} className={`timeline__item timeline__item--${change.to}`}>
              <span className="timeline__dot" aria-hidden="true" />
              <span className="timeline__to">{statusLabel(change.to)}</span>
              <time className="timeline__at mono" dateTime={change.at}>
                {formatExact(change.at)}
              </time>
              {change.reason && <span className="timeline__reason">{change.reason}</span>}
            </li>
          ))}
        </ol>
      )}

      <h3 className="detail__subhead" id={`${headingId}-deliveries`}>
        Deliveries
      </h3>
      {!published && <p className="detail__muted">Not published yet, so nothing has been sent.</p>}
      {deliveries?.state === 'failed' && <p className="detail__error">{deliveries.message}</p>}
      {deliveries?.state === 'loading' && <p className="detail__muted">Loading…</p>}
      {deliveries?.state === 'done' && deliveries.value.length === 0 && (
        <p className="detail__muted">Waiting for distribution-service to pick up the event.</p>
      )}
      {deliveries?.state === 'done' && deliveries.value.length > 0 && (
        <ul className="deliveries" aria-labelledby={`${headingId}-deliveries`}>
          {deliveries.value.map((d) => (
            <li key={`${d.eventId}-${d.destination}`} className={`delivery delivery--${d.status.toLowerCase()}`}>
              <span className="delivery__dest mono">{d.destination}</span>
              <span className="delivery__state">{DELIVERY_LABEL[d.status]}</span>
              <span className="delivery__attempts">
                {d.attempts === 1 ? '1 attempt' : `${d.attempts} attempts`}
              </span>
              {d.lastError && d.status !== 'SENT' && <span className="delivery__error">{d.lastError}</span>}
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
