/*
 * Programmer: Michael Soto
 * Date: 2026-12-05
 * Version: 0.7.0
 * Intent: Everything the page reads from the two services, behind one small interface.
 * Decision: The page depends on the TrackerApi interface, not on fetch, so the tests and
 *           the demo build hand it other implementations. Every address is relative to
 *           the page's own origin: nginx in the container, and Vite while developing,
 *           forward /api to asset-api and /distribution to distribution-service, so the
 *           browser never makes a cross-origin call. The status counts reuse the list
 *           endpoint with size=1 and read its total, which needs no new endpoint and stays
 *           correct under the sport filter. Failures become an ApiError that names the
 *           service, because "distribution-service could not be reached" tells someone on
 *           call where to look.
 */
import { STATUSES } from './types';
import type { ClipPage, ClipStatus, Delivery, StatusChange } from './types';

/** Filters and paging for the clip list. */
export interface ClipQuery {
  page: number;
  size: number;
  status?: ClipStatus;
  sport?: string;
}

/** How many clips there are in total and in each status. */
export type StatusCounts = Record<ClipStatus | 'all', number>;

/** The reads the page needs. */
export interface TrackerApi {
  /** One page of clips, newest first. */
  listClips(query: ClipQuery): Promise<ClipPage>;
  /** Clip counts for the status tabs, under the same sport filter as the list. */
  countByStatus(sport?: string): Promise<StatusCounts>;
  /** A clip's status changes, oldest first. */
  history(clipId: string): Promise<StatusChange[]>;
  /** Where a published clip was sent. */
  deliveries(clipId: string): Promise<Delivery[]>;
}

/** Which service a request went to. */
export type ServiceName = 'asset-api' | 'distribution-service';

/** A request that failed, with the HTTP status (0 when nothing answered). */
export class ApiError extends Error {
  readonly status: number;
  readonly service: ServiceName;

  /**
   * Creates the error.
   *
   * @param service the service that failed
   * @param status  its HTTP status, or 0 when it could not be reached
   * @param message what to show
   */
  constructor(service: ServiceName, status: number, message: string) {
    super(message);
    this.name = 'ApiError';
    this.service = service;
    this.status = status;
  }
}

type Fetch = (url: string, init?: RequestInit) => Promise<Response>;

/**
 * Creates the client that talks to the real services.
 *
 * @param fetchFn the fetch to use; tests pass a fake
 * @returns the client
 */
export function createHttpApi(fetchFn: Fetch = (url, init) => fetch(url, init)): TrackerApi {
  /**
   * Reads JSON from one service, turning any failure into an ApiError.
   *
   * @param service which service the address belongs to
   * @param url     the address, relative to the page
   * @returns the parsed body
   */
  async function getJson<T>(service: ServiceName, url: string): Promise<T> {
    let response: Response;
    try {
      response = await fetchFn(url, { headers: { Accept: 'application/json' } });
    } catch {
      throw new ApiError(service, 0, `${service} could not be reached.`);
    }
    if (!response.ok) {
      const detail = await problemDetail(response);
      throw new ApiError(service, response.status, detail ?? `${service} answered ${response.status}.`);
    }
    return (await response.json()) as T;
  }

  /**
   * Builds the list address with only the filters that are set.
   *
   * @param query the filters and paging
   * @returns the address
   */
  function clipsUrl(query: ClipQuery): string {
    const params = new URLSearchParams({ page: String(query.page), size: String(query.size) });
    if (query.status) params.set('status', query.status);
    const sport = query.sport?.trim();
    if (sport) params.set('sport', sport);
    return `/api/v1/clips?${params}`;
  }

  return {
    listClips: (query) => getJson<ClipPage>('asset-api', clipsUrl(query)),

    async countByStatus(sport) {
      const keys = ['all', ...STATUSES] as const;
      const totals = await Promise.all(
        keys.map((key) =>
          getJson<ClipPage>(
            'asset-api',
            clipsUrl({ page: 0, size: 1, status: key === 'all' ? undefined : key, sport }),
          ).then((page) => page.page.totalElements),
        ),
      );
      return Object.fromEntries(keys.map((key, i) => [key, totals[i]])) as StatusCounts;
    },

    history: (clipId) =>
      getJson<StatusChange[]>('asset-api', `/api/v1/clips/${encodeURIComponent(clipId)}/history`),

    deliveries: (clipId) =>
      getJson<Delivery[]>(
        'distribution-service',
        `/distribution/api/v1/deliveries?clipId=${encodeURIComponent(clipId)}`,
      ),
  };
}

/**
 * Reads the "detail" of an RFC 9457 problem body, if the answer has one.
 *
 * @param response the failed answer
 * @returns the detail, or undefined when the body is not a problem detail
 */
async function problemDetail(response: Response): Promise<string | undefined> {
  try {
    const body = (await response.json()) as { detail?: unknown };
    return typeof body.detail === 'string' && body.detail ? body.detail : undefined;
  } catch {
    return undefined;
  }
}
