/*
 * Programmer: Michael Soto
 * Date: 2026-12-05
 * Version: 0.7.0
 * Intent: Sample clips for the demo build, so the page can be shown without the services
 *         running.
 * Decision: It answers through the same TrackerApi as the real client and follows the same
 *           rules: newest first by when the clip came in, sport matched in any case, a history that walks the real
 *           status rules, and deliveries only for published clips. Times are counted back
 *           from when the page opened, so the list always looks recent. Two deliveries show
 *           the failure paths: one still being retried and one moved to the dead-letter
 *           topic. Only the demo build loads this file.
 */
import type { StatusCounts, TrackerApi } from './api';
import { STATUSES } from './types';
import type { Clip, ClipStatus, Delivery, StatusChange } from './types';

interface Sample {
  title: string;
  sport: string;
  event: string;
  seconds: number;
  status: ClipStatus;
  minutesAgo: number;
  reason?: string;
}

const SAMPLES: Sample[] = [
  { title: 'Buzzer-beater from half court', sport: 'Basketball', event: 'Western semifinal, game 3', seconds: 42, status: 'published', minutesAgo: 2 },
  { title: 'Bicycle kick in stoppage time', sport: 'Soccer', event: 'League match, week 16', seconds: 58, status: 'processing', minutesAgo: 4 },
  { title: 'Walk-off grand slam', sport: 'Baseball', event: 'Wild card, game 2', seconds: 74, status: 'ready', minutesAgo: 7 },
  { title: 'Pick-six on the opening drive', sport: 'Football', event: 'Week 14, Sunday night', seconds: 36, status: 'published', minutesAgo: 9 },
  { title: 'Overtime winner off the rush', sport: 'Hockey', event: 'Rivalry night', seconds: 49, status: 'received', minutesAgo: 11 },
  { title: 'Full press conference', sport: 'Football', event: 'Week 14 postgame', seconds: 1876, status: 'failed', minutesAgo: 14, reason: 'Transcode failed: audio track missing' },
  { title: 'Ace to save the set', sport: 'Tennis', event: 'Quarterfinal', seconds: 21, status: 'published', minutesAgo: 18 },
  { title: 'Penalty save, top corner', sport: 'Soccer', event: 'Cup round of 16', seconds: 33, status: 'published', minutesAgo: 25 },
  { title: 'Alley-oop in transition', sport: 'Basketball', event: 'Regular season', seconds: 18, status: 'received', minutesAgo: 31 },
  { title: 'Eagle putt from off the green', sport: 'Golf', event: 'Final round', seconds: 27, status: 'ready', minutesAgo: 38 },
  { title: 'Diving catch in the gap', sport: 'Baseball', event: 'Wild card, game 1', seconds: 22, status: 'processing', minutesAgo: 44 },
  { title: 'Hat trick, all three goals', sport: 'Hockey', event: 'Saturday showcase', seconds: 96, status: 'published', minutesAgo: 52 },
  { title: 'Fourth-down stop at the goal line', sport: 'Football', event: 'Week 14, Monday night', seconds: 31, status: 'ready', minutesAgo: 66 },
  { title: 'Free kick over the wall', sport: 'Soccer', event: 'League match, week 16', seconds: 29, status: 'failed', minutesAgo: 80, reason: 'Source file was cut off after 12 seconds' },
  { title: 'Triple-double highlights', sport: 'Basketball', event: 'Eastern semifinal, game 1', seconds: 212, status: 'published', minutesAgo: 95 },
  { title: 'Match point rally', sport: 'Tennis', event: 'Semifinal', seconds: 47, status: 'received', minutesAgo: 120 },
  { title: 'Hole-in-one on the par 3', sport: 'Golf', event: 'Round two', seconds: 19, status: 'published', minutesAgo: 150 },
  { title: 'Kickoff return for a touchdown', sport: 'Football', event: 'Week 14, Thursday night', seconds: 28, status: 'published', minutesAgo: 190 },
  { title: 'Sliding save on the line', sport: 'Soccer', event: 'Cup quarterfinal', seconds: 24, status: 'processing', minutesAgo: 240 },
  { title: 'No-look pass to the corner three', sport: 'Basketball', event: 'Regular season', seconds: 15, status: 'published', minutesAgo: 300 },
  { title: 'Shorthanded breakaway goal', sport: 'Hockey', event: 'Rivalry night', seconds: 26, status: 'ready', minutesAgo: 420 },
  { title: 'Pregame warmups', sport: 'Baseball', event: 'Wild card, game 1', seconds: 640, status: 'failed', minutesAgo: 600, reason: 'Rights not cleared for this feed' },
  { title: 'Final lap overtake', sport: 'Motorsport', event: 'Season finale', seconds: 64, status: 'published', minutesAgo: 900 },
  { title: 'Buzzer-beater, alternate angle', sport: 'Basketball', event: 'Western semifinal, game 3', seconds: 40, status: 'received', minutesAgo: 1500 },
  { title: 'Season highlights reel', sport: 'Soccer', event: 'End of season', seconds: 3720, status: 'published', minutesAgo: 4300 },
];

/** The statuses a clip passes through on the way to each status, after received. */
const PATH: Record<ClipStatus, ClipStatus[]> = {
  received: [],
  processing: ['processing'],
  ready: ['processing', 'ready'],
  published: ['processing', 'ready', 'published'],
  failed: ['processing', 'failed'],
};

/** The moves asset-api allows from each status. */
const NEXT: Record<ClipStatus, ClipStatus[]> = {
  received: ['processing', 'failed'],
  processing: ['ready', 'failed'],
  ready: ['published', 'failed'],
  published: [],
  failed: ['received'],
};

const DESTINATIONS = ['web', 'mobile-app', 'social'] as const;

/**
 * Creates the demo API.
 *
 * @param now the moment the sample times count back from
 * @returns an API over the sample clips
 */
export function createDemoApi(now: Date = new Date()): TrackerApi {
  const at = (minutesAgo: number) => new Date(now.getTime() - minutesAgo * 60_000).toISOString();
  const histories = new Map<string, StatusChange[]>();
  const deliveries = new Map<string, Delivery[]>();
  let publishedSeen = 0;

  const clips: Clip[] = SAMPLES.map((sample, i) => {
    const id = `00000000-0000-4000-8000-${String(i + 1).padStart(12, '0')}`;
    const steps = PATH[sample.status];
    const received = sample.minutesAgo + 3 * steps.length + 2;
    const history: StatusChange[] = [{ from: null, to: 'received', reason: null, at: at(received) }];
    steps.forEach((to, n) => {
      history.push({
        from: history[history.length - 1].to,
        to,
        reason: to === 'failed' ? (sample.reason ?? null) : null,
        at: at(sample.minutesAgo + 3 * (steps.length - 1 - n)),
      });
    });
    histories.set(id, history);

    if (sample.status === 'published') {
      publishedSeen += 1;
      deliveries.set(
        id,
        DESTINATIONS.map((destination) => {
          const retrying = publishedSeen === 1 && destination === 'social';
          const dead = publishedSeen === 3 && destination === 'social';
          return {
            eventId: `${id}-published`,
            clipId: id,
            destination,
            status: dead ? 'DEAD_LETTERED' : retrying ? 'FAILED' : 'SENT',
            attempts: dead ? 4 : retrying ? 2 : 1,
            lastError: dead || retrying ? 'social answered 503 Service Unavailable' : null,
            updatedAt: at(Math.max(sample.minutesAgo - 1, 0)),
          } satisfies Delivery;
        }),
      );
    }

    return {
      id,
      title: sample.title,
      sport: sample.sport,
      event: sample.event,
      durationSeconds: sample.seconds,
      source: 'demo-feed',
      status: sample.status,
      failureReason: sample.status === 'failed' ? (sample.reason ?? null) : null,
      allowedTransitions: NEXT[sample.status],
      createdAt: at(received),
      updatedAt: at(sample.minutesAgo),
    };
  }).sort((a, b) => Date.parse(b.createdAt) - Date.parse(a.createdAt) || a.id.localeCompare(b.id));

  /**
   * Filters the sample clips the way asset-api does.
   *
   * @param status only this status, if set
   * @param sport  only this sport, any case, if set
   * @returns the matching clips, newest first
   */
  const matching = (status?: ClipStatus, sport?: string) =>
    clips.filter(
      (c) =>
        (!status || c.status === status) &&
        (!sport?.trim() || c.sport.toLowerCase() === sport.trim().toLowerCase()),
    );

  return {
    async listClips({ page, size, status, sport }) {
      const found = matching(status, sport);
      return {
        content: found.slice(page * size, page * size + size),
        page: { number: page, size, totalElements: found.length, totalPages: Math.ceil(found.length / size) },
      };
    },
    async countByStatus(sport) {
      const counts = { all: matching(undefined, sport).length } as StatusCounts;
      for (const status of STATUSES) counts[status] = matching(status, sport).length;
      return counts;
    },
    async history(clipId) {
      return histories.get(clipId) ?? [];
    },
    async deliveries(clipId) {
      return deliveries.get(clipId) ?? [];
    },
  };
}
