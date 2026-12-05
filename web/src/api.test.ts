/*
 * Programmer: Michael Soto
 * Date: 2026-12-05
 * Version: 0.7.0
 * Intent: Unit tests for the HTTP client: the addresses it calls and how it reports
 *         failures.
 * Decision: A fake fetch records each address and answers from a small table, so the
 *           tests check the exact query strings without a server.
 */
import { describe, expect, it, vi } from 'vitest';
import { ApiError, createHttpApi } from './api';

/**
 * Builds a fake fetch that answers every request with the same status and body.
 *
 * @param status the HTTP status to answer with
 * @param body   the JSON body, or a function of the address
 * @returns the fake, whose calls the test can read
 */
function fakeFetch(status: number, body: unknown | ((url: string) => unknown)) {
  return vi.fn(async (url: string) => {
    const payload = typeof body === 'function' ? (body as (u: string) => unknown)(url) : body;
    return new Response(JSON.stringify(payload), {
      status,
      headers: { 'Content-Type': 'application/json' },
    });
  });
}

const EMPTY_PAGE = { content: [], page: { number: 0, size: 20, totalElements: 0, totalPages: 0 } };

describe('listClips', () => {
  /** Checks that only the filters that are set go into the query string. */
  it('sends the page, size and only the filters that are set', async () => {
    const fetch = fakeFetch(200, EMPTY_PAGE);
    const api = createHttpApi(fetch);

    await api.listClips({ page: 2, size: 10 });
    await api.listClips({ page: 0, size: 20, status: 'failed', sport: 'Hockey ' });

    expect(fetch.mock.calls[0][0]).toBe('/api/v1/clips?page=2&size=10');
    expect(fetch.mock.calls[1][0]).toBe('/api/v1/clips?page=0&size=20&status=failed&sport=Hockey');
  });

  /** Checks that a blank sport filter is left out rather than sent empty. */
  it('leaves out a blank sport', async () => {
    const fetch = fakeFetch(200, EMPTY_PAGE);

    await createHttpApi(fetch).listClips({ page: 0, size: 20, sport: '   ' });

    expect(fetch.mock.calls[0][0]).toBe('/api/v1/clips?page=0&size=20');
  });
});

describe('countByStatus', () => {
  /** Checks that the counts come from each list's total, one small request per status. */
  it('reads the total for all clips and for each status', async () => {
    const totals: Record<string, number> = { all: 9, received: 2, processing: 1, ready: 0, published: 5, failed: 1 };
    const fetch = fakeFetch(200, (url: string) => {
      const status = new URL(url, 'http://x').searchParams.get('status') ?? 'all';
      return { ...EMPTY_PAGE, page: { ...EMPTY_PAGE.page, size: 1, totalElements: totals[status] } };
    });

    const counts = await createHttpApi(fetch).countByStatus('Soccer');

    expect(counts).toEqual(totals);
    expect(fetch).toHaveBeenCalledTimes(6);
    for (const [url] of fetch.mock.calls) {
      const params = new URL(String(url), 'http://x').searchParams;
      expect(params.get('size')).toBe('1');
      expect(params.get('sport')).toBe('Soccer');
    }
  });
});

describe('history and deliveries', () => {
  /** Checks that each read goes to the right service's path. */
  it('calls asset-api for history and distribution-service for deliveries', async () => {
    const fetch = fakeFetch(200, []);
    const api = createHttpApi(fetch);

    await api.history('c1');
    await api.deliveries('c1');

    expect(fetch.mock.calls[0][0]).toBe('/api/v1/clips/c1/history');
    expect(fetch.mock.calls[1][0]).toBe('/distribution/api/v1/deliveries?clipId=c1');
  });
});

describe('errors', () => {
  /** Checks that a failed answer becomes an ApiError naming the service and the API's own detail. */
  it('turns an error answer into an ApiError with the detail', async () => {
    const fetch = fakeFetch(404, { title: 'Not Found', detail: 'No clip with id c9' });

    const failure = createHttpApi(fetch).history('c9');

    await expect(failure).rejects.toBeInstanceOf(ApiError);
    await expect(failure).rejects.toMatchObject({ status: 404, service: 'asset-api', message: 'No clip with id c9' });
  });

  /** Checks that an unreachable service still gives a message that names it. */
  it('names the service when it cannot be reached', async () => {
    const fetch = vi.fn(async () => {
      throw new TypeError('Failed to fetch');
    });

    await expect(createHttpApi(fetch).deliveries('c1')).rejects.toMatchObject({
      status: 0,
      service: 'distribution-service',
      message: 'distribution-service could not be reached.',
    });
  });

  /** Checks the fallback message when an error answer has no detail. */
  it('falls back to the status code when there is no detail', async () => {
    const fetch = vi.fn(async () => new Response('Bad gateway', { status: 502 }));

    await expect(createHttpApi(fetch).listClips({ page: 0, size: 20 })).rejects.toMatchObject({
      status: 502,
      message: 'asset-api answered 502.',
    });
  });
});
