/*
 * Programmer: Michael Soto
 * Date: 2026-12-05
 * Version: 0.7.0
 * Intent: Checks that the demo build's sample data behaves like the real services.
 * Decision: The demo is what someone sees without the stack running, so its filters,
 *           counts, history and deliveries must follow the same rules as asset-api and
 *           distribution-service, or the demo would show things the real system never
 *           does.
 */
import { describe, expect, it } from 'vitest';
import { createDemoApi } from './demoApi';
import { STATUSES } from './types';

const NOW = new Date('2026-12-05T15:00:00Z');

describe('createDemoApi', () => {
  /** Checks that the status counts add up to the total, with every status present. */
  it('has clips in every status and counts that add up', async () => {
    const counts = await createDemoApi(NOW).countByStatus();

    for (const status of STATUSES) expect(counts[status]).toBeGreaterThan(0);
    expect(STATUSES.reduce((sum, s) => sum + counts[s], 0)).toBe(counts.all);
  });

  /** Checks that the list filters by status and sport and comes newest first, by when each clip came in. */
  it('filters and sorts like asset-api', async () => {
    const api = createDemoApi(NOW);

    const failed = await api.listClips({ page: 0, size: 100, status: 'failed' });
    const soccer = await api.listClips({ page: 0, size: 100, sport: 'SOCCER' });
    const all = await api.listClips({ page: 0, size: 100 });

    expect(failed.content.every((c) => c.status === 'failed' && c.failureReason)).toBe(true);
    expect(soccer.content.length).toBeGreaterThan(0);
    expect(soccer.content.every((c) => c.sport === 'Soccer')).toBe(true);
    const times = all.content.map((c) => Date.parse(c.createdAt));
    expect(times).toEqual([...times].sort((a, b) => b - a));
  });

  /** Checks that every history starts at received and ends at the clip's status. */
  it('gives every clip a history that ends where the clip is', async () => {
    const api = createDemoApi(NOW);
    const { content } = await api.listClips({ page: 0, size: 100 });

    for (const clip of content) {
      const history = await api.history(clip.id);
      expect(history[0]).toMatchObject({ from: null, to: 'received' });
      expect(history.at(-1)!.to).toBe(clip.status);
    }
  });

  /** Checks that only published clips have deliveries, one per destination. */
  it('has deliveries only for published clips', async () => {
    const api = createDemoApi(NOW);
    const { content } = await api.listClips({ page: 0, size: 100 });

    for (const clip of content) {
      const deliveries = await api.deliveries(clip.id);
      if (clip.status === 'published') {
        expect(deliveries.map((d) => d.destination).sort()).toEqual(['mobile-app', 'social', 'web']);
      } else {
        expect(deliveries).toEqual([]);
      }
    }
  });
});
