/*
 * Programmer: Michael Soto
 * Date: 2026-12-05
 * Version: 0.7.0
 * Intent: Sample clips and a fake TrackerApi for the component tests.
 * Decision: The fake filters and pages its clips the way asset-api does, and every method
 *           is a Vitest spy, so a test can both see the page change and check what was
 *           asked for. A test overrides a single method when it needs a failure.
 */
import { vi } from 'vitest';
import type { ClipQuery, StatusCounts, TrackerApi } from '../api';
import { STATUSES } from '../types';
import type { Clip, ClipStatus, Delivery, StatusChange } from '../types';

let nextId = 1;

/**
 * Makes a clip with sensible defaults.
 *
 * @param overrides the fields this test cares about
 * @returns the clip
 */
export function clip(overrides: Partial<Clip> = {}): Clip {
  const id = overrides.id ?? `clip-${nextId++}`;
  return {
    id,
    title: 'Buzzer-beater from half court',
    sport: 'Basketball',
    event: 'Lakers at Celtics',
    durationSeconds: 42,
    source: 'arena-feed',
    status: 'received',
    failureReason: null,
    allowedTransitions: ['processing', 'failed'],
    createdAt: '2026-12-05T14:00:00Z',
    updatedAt: '2026-12-05T14:30:00Z',
    ...overrides,
  };
}

/** What the fake answers with. */
export interface FakeData {
  clips: Clip[];
  history?: Record<string, StatusChange[]>;
  deliveries?: Record<string, Delivery[]>;
}

/**
 * Builds a fake API over a fixed set of clips.
 *
 * @param data the clips, and any history and deliveries by clip id
 * @returns the fake, with every method a spy
 */
export function fakeApi(data: FakeData) {
  /**
   * Filters the clips as asset-api would.
   *
   * @param status only this status, if set
   * @param sport  only this sport, any case, if set
   * @returns the matching clips
   */
  const matching = (status?: ClipStatus, sport?: string) =>
    data.clips.filter(
      (c) =>
        (!status || c.status === status) &&
        (!sport?.trim() || c.sport.toLowerCase() === sport.trim().toLowerCase()),
    );

  const api = {
    listClips: vi.fn(async (query: ClipQuery) => {
      const all = matching(query.status, query.sport);
      const start = query.page * query.size;
      return {
        content: all.slice(start, start + query.size),
        page: {
          number: query.page,
          size: query.size,
          totalElements: all.length,
          totalPages: Math.ceil(all.length / query.size),
        },
      };
    }),
    countByStatus: vi.fn(async (sport?: string) => {
      const counts = { all: matching(undefined, sport).length } as StatusCounts;
      for (const status of STATUSES) counts[status] = matching(status, sport).length;
      return counts;
    }),
    history: vi.fn(async (clipId: string) => data.history?.[clipId] ?? []),
    deliveries: vi.fn(async (clipId: string) => data.deliveries?.[clipId] ?? []),
  } satisfies TrackerApi;
  return api;
}
