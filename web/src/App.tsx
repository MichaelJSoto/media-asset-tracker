/*
 * Programmer: Michael Soto
 * Date: 2026-12-05
 * Version: 0.7.0
 * Intent: The page: a header with the status filter and sport search, the clip list with
 *         paging, and the details of the clip that is open.
 * Decision: All state lives here and flows down, which is enough for one page and needs
 *         no state library. The API arrives as a prop, so the tests and the demo build
 *         pass their own. The list refreshes itself (every 10 seconds by default, and not
 *         while the tab is hidden), because clips move through their statuses on their
 *         own; an answer that arrives after a newer request started is dropped, so a slow
 *         reply never overwrites a fresh one. The sport search waits 300 ms after the
 *         last key before it asks, and any filter change goes back to the first page.
 */
import { useCallback, useEffect, useRef, useState } from 'react';
import type { StatusCounts, TrackerApi } from './api';
import { ClipDetail } from './components/ClipDetail';
import { ClipTable } from './components/ClipTable';
import { StatusFilter } from './components/StatusFilter';
import { formatExact } from './format';
import type { Clip, ClipPage, ClipStatus } from './types';

interface Props {
  api: TrackerApi;
  /** Clips per page. */
  pageSize?: number;
  /** How often the list reloads on its own, in milliseconds; 0 turns it off. */
  refreshMs?: number;
  /** The current time; tests fix it. */
  now?: () => Date;
}

/**
 * Waits until a value has stopped changing for a while.
 *
 * @param value the value to follow
 * @param ms    how long it must stay the same
 * @returns the value as of the last pause
 */
function useSettled<T>(value: T, ms: number): T {
  const [settled, setSettled] = useState(value);
  useEffect(() => {
    const timer = setTimeout(() => setSettled(value), ms);
    return () => clearTimeout(timer);
  }, [value, ms]);
  return settled;
}

/**
 * Renders the page.
 *
 * @param props see Props
 * @returns the page
 */
export default function App({ api, pageSize = 20, refreshMs = 10_000, now = () => new Date() }: Props) {
  const [status, setStatus] = useState<ClipStatus | undefined>();
  const [sportInput, setSportInput] = useState('');
  const sport = useSettled(sportInput, 300);
  const [page, setPage] = useState(0);
  const [result, setResult] = useState<ClipPage>();
  const [counts, setCounts] = useState<StatusCounts>();
  const [error, setError] = useState<string>();
  const [loadedAt, setLoadedAt] = useState<string>();
  const [selected, setSelected] = useState<Clip>();
  const [tick, setTick] = useState(0);
  const latest = useRef(0);

  const clock = useRef(now);
  useEffect(() => {
    clock.current = now;
  });

  // Loads the page of clips and the counts together; a newer request wins over an older one.
  useEffect(() => {
    const request = ++latest.current;
    Promise.all([api.listClips({ page, size: pageSize, status, sport }), api.countByStatus(sport)]).then(
      ([list, totals]) => {
        if (request !== latest.current) return;
        if (list.content.length === 0 && page > 0) {
          // The clips on this page are gone, so show the last page that still has some.
          setPage(Math.max(list.page.totalPages - 1, 0));
          return;
        }
        setResult(list);
        setCounts(totals);
        setError(undefined);
        setLoadedAt(clock.current().toISOString());
        setSelected((open) => (open ? (list.content.find((c) => c.id === open.id) ?? open) : open));
      },
      (e: unknown) => {
        if (request !== latest.current) return;
        setError(e instanceof Error ? e.message : String(e));
      },
    );
  }, [api, page, pageSize, status, sport, tick]);

  useEffect(() => {
    if (!refreshMs) return;
    const timer = setInterval(() => {
      if (document.visibilityState !== 'hidden') setTick((t) => t + 1);
    }, refreshMs);
    return () => clearInterval(timer);
  }, [refreshMs]);

  const close = useCallback(() => {
    const id = selected?.id;
    setSelected(undefined);
    if (id) document.querySelector<HTMLButtonElement>(`[data-clip-id="${CSS.escape(id)}"]`)?.focus();
  }, [selected]);

  useEffect(() => {
    if (!selected) return;
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && close();
    document.addEventListener('keydown', onKey);
    return () => document.removeEventListener('keydown', onKey);
  }, [selected, close]);

  const filtered = status !== undefined || sport.trim() !== '';
  const info = result?.page;

  return (
    <div className={selected ? 'shell has-detail' : 'shell'}>
      <header className="masthead">
        <div className="masthead__title">
          <p className="eyebrow">Media asset tracker</p>
          <h1>Clips</h1>
        </div>
        <p className="masthead__meta">
          {loadedAt ? (
            <>
              Updated <time dateTime={loadedAt}>{formatExact(loadedAt)}</time>
              {refreshMs > 0 && <span className="masthead__live"> · refreshes every {Math.round(refreshMs / 1000)} s</span>}
            </>
          ) : (
            'Loading…'
          )}
        </p>
      </header>

      <div className="toolbar">
        <StatusFilter
          value={status}
          counts={counts}
          onChange={(next) => {
            setStatus(next);
            setPage(0);
          }}
        />
        <label className="search">
          <span className="search__label">Sport</span>
          <input
            type="search"
            value={sportInput}
            placeholder="Any sport"
            autoComplete="off"
            spellCheck={false}
            onChange={(e) => {
              setSportInput(e.target.value);
              setPage(0);
            }}
          />
        </label>
      </div>

      <main className="workspace">
        <div className="listing">
          {error && (
            <div className="notice notice--error" role="alert">
              <p>{error}</p>
              <button type="button" className="button" onClick={() => setTick((t) => t + 1)}>
                Try again
              </button>
            </div>
          )}

          {result && result.content.length > 0 && (
            <ClipTable clips={result.content} selectedId={selected?.id} onSelect={setSelected} now={now()} />
          )}

          {result && result.content.length === 0 && !filtered && (
            <div className="notice">
              <p className="notice__title">No clips yet</p>
              <p>Clips show up here as soon as asset-api receives them. To add one:</p>
              <pre className="mono">
                {`curl -X POST localhost:8080/api/v1/clips \\
  -H 'Content-Type: application/json' \\
  -d '{"title":"Buzzer-beater","sport":"Basketball",
       "durationSeconds":42,"source":"arena-feed"}'`}
              </pre>
              <p className="notice__hint">That is a POST /api/v1/clips request; the API docs are at localhost:8080/swagger-ui.html.</p>
            </div>
          )}

          {result && result.content.length === 0 && filtered && (
            <div className="notice">
              <p className="notice__title">No clips match these filters</p>
              <p>Pick another status or clear the sport search.</p>
            </div>
          )}

          {info && info.totalPages > 1 && (
            <nav className="pager" aria-label="Pages">
              <button type="button" className="button" disabled={page === 0} onClick={() => setPage(page - 1)}>
                Newer
              </button>
              <span className="pager__where">
                Page {info.number + 1} of {info.totalPages}
              </span>
              <button
                type="button"
                className="button"
                disabled={page + 1 >= info.totalPages}
                onClick={() => setPage(page + 1)}
              >
                Older
              </button>
            </nav>
          )}
        </div>

        {selected && (
          <ClipDetail key={selected.id} api={api} clip={selected} refreshTick={tick} onClose={close} />
        )}
      </main>
    </div>
  );
}
