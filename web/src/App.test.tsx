/*
 * Programmer: Michael Soto
 * Date: 2026-12-05
 * Version: 0.7.0
 * Intent: Tests of the page as someone uses it: the list, the status filter, the sport
 *         search, paging, the clip details and what happens when a service is down.
 * Decision: Each test renders the whole App over the fake API and finds things by role
 *           and visible text, the way a person would, so the tests survive changes to the
 *           markup that a person would not notice.
 */
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { ApiError } from './api';
import App from './App';
import { clip, fakeApi } from './test/fakes';

const NOW = new Date('2026-12-05T15:00:00Z');

describe('the clip list', () => {
  /** Checks that each clip shows its title, sport, length, status and age. */
  it('lists clips with their status', async () => {
    const api = fakeApi({
      clips: [
        clip({ title: 'Walk-off homer', sport: 'Baseball', status: 'published', durationSeconds: 75 }),
        clip({ title: 'Penalty save', sport: 'Soccer', status: 'failed', failureReason: 'Corrupt file' }),
      ],
    });

    render(<App api={api} now={() => NOW} />);

    const row = (await screen.findByRole('button', { name: 'Walk-off homer' })).closest('tr')!;
    expect(within(row).getByText('Baseball')).toBeInTheDocument();
    expect(within(row).getByText('1:15')).toBeInTheDocument();
    expect(within(row).getByText('Published')).toBeInTheDocument();
    expect(within(row).getByText('30 min ago')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Penalty save' })).toBeInTheDocument();
  });

  /** Checks that an empty system says so and shows how to add a clip. */
  it('explains how to add a clip when there are none', async () => {
    render(<App api={fakeApi({ clips: [] })} now={() => NOW} />);

    expect(await screen.findByText('No clips yet')).toBeInTheDocument();
    expect(screen.getByText(/POST \/api\/v1\/clips/)).toBeInTheDocument();
  });
});

describe('filters', () => {
  /** Checks that the status buttons show counts and narrow the list. */
  it('filters by status and shows each count', async () => {
    const api = fakeApi({
      clips: [
        clip({ title: 'A', status: 'published' }),
        clip({ title: 'B', status: 'failed' }),
        clip({ title: 'C', status: 'failed' }),
      ],
    });
    render(<App api={api} now={() => NOW} />);

    const failed = await screen.findByRole('button', { name: /^Failed\s*2$/ });
    expect(screen.getByRole('button', { name: /^All\s*3$/ })).toHaveAttribute('aria-pressed', 'true');

    await userEvent.click(failed);

    await waitFor(() => expect(screen.queryByRole('button', { name: 'A' })).not.toBeInTheDocument());
    expect(screen.getByRole('button', { name: 'B' })).toBeInTheDocument();
    expect(failed).toHaveAttribute('aria-pressed', 'true');
    expect(api.listClips).toHaveBeenLastCalledWith(expect.objectContaining({ status: 'failed', page: 0 }));
  });

  /** Checks that the sport search narrows both the list and the counts. */
  it('searches by sport', async () => {
    const api = fakeApi({
      clips: [clip({ title: 'Dunk', sport: 'Basketball' }), clip({ title: 'Goal', sport: 'Hockey' })],
    });
    render(<App api={api} now={() => NOW} />);
    await screen.findByRole('button', { name: 'Dunk' });

    await userEvent.type(screen.getByRole('searchbox', { name: 'Sport' }), 'hockey');

    await waitFor(() => expect(screen.queryByRole('button', { name: 'Dunk' })).not.toBeInTheDocument());
    expect(screen.getByRole('button', { name: 'Goal' })).toBeInTheDocument();
    expect(api.countByStatus).toHaveBeenLastCalledWith('hockey');
  });

  /** Checks that a filter with no matches says so instead of looking empty. */
  it('says when nothing matches the filters', async () => {
    render(<App api={fakeApi({ clips: [clip({ status: 'published' })] })} now={() => NOW} />);

    await userEvent.click(await screen.findByRole('button', { name: /^Failed/ }));

    expect(await screen.findByText('No clips match these filters')).toBeInTheDocument();
  });
});

describe('paging', () => {
  /** Checks that Older and Newer move through the pages and stop at the ends. */
  it('moves between pages', async () => {
    const clips = Array.from({ length: 25 }, (_, i) => clip({ title: `Clip ${i + 1}` }));
    render(<App api={fakeApi({ clips })} now={() => NOW} pageSize={20} />);

    expect(await screen.findByText('Page 1 of 2')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Newer' })).toBeDisabled();

    await userEvent.click(screen.getByRole('button', { name: 'Older' }));

    expect(await screen.findByRole('button', { name: 'Clip 21' })).toBeInTheDocument();
    expect(screen.getByText('Page 2 of 2')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Older' })).toBeDisabled();
  });

  /** Checks that a page emptied by a refresh moves back to the last page that has clips. */
  it('steps back when the last page empties', async () => {
    const data = { clips: Array.from({ length: 25 }, (_, i) => clip({ title: `Clip ${i + 1}` })) };
    render(<App api={fakeApi(data)} now={() => NOW} pageSize={20} refreshMs={50} />);
    await userEvent.click(await screen.findByRole('button', { name: 'Older' }));
    expect(await screen.findByText('Page 2 of 2')).toBeInTheDocument();

    data.clips = data.clips.slice(0, 20);

    expect(await screen.findByRole('button', { name: 'Clip 1' })).toBeInTheDocument();
    expect(screen.queryByRole('navigation', { name: 'Pages' })).not.toBeInTheDocument();
  });
});

describe('clip details', () => {
  /** Checks that opening a published clip shows its history and every delivery. */
  it('shows the history and deliveries of a published clip', async () => {
    const published = clip({ id: 'p1', title: 'Hat trick', status: 'published', allowedTransitions: [] });
    const api = fakeApi({
      clips: [published],
      history: {
        p1: [
          { from: null, to: 'received', reason: null, at: '2026-12-05T14:00:00Z' },
          { from: 'received', to: 'processing', reason: null, at: '2026-12-05T14:05:00Z' },
          { from: 'processing', to: 'ready', reason: null, at: '2026-12-05T14:10:00Z' },
          { from: 'ready', to: 'published', reason: null, at: '2026-12-05T14:30:00Z' },
        ],
      },
      deliveries: {
        p1: [
          { eventId: 'e1', clipId: 'p1', destination: 'web', status: 'SENT', attempts: 1, lastError: null, updatedAt: '2026-12-05T14:30:01Z' },
          { eventId: 'e1', clipId: 'p1', destination: 'social', status: 'DEAD_LETTERED', attempts: 4, lastError: 'social is down', updatedAt: '2026-12-05T14:30:09Z' },
        ],
      },
    });
    render(<App api={api} now={() => NOW} />);

    await userEvent.click(await screen.findByRole('button', { name: 'Hat trick' }));

    const details = await screen.findByRole('region', { name: 'Hat trick' });
    const history = await within(details).findByRole('list', { name: 'Status history' });
    expect(within(history).getAllByRole('listitem')).toHaveLength(4);
    const deliveries = await within(details).findByRole('list', { name: 'Deliveries' });
    expect(within(deliveries).getByText('web')).toBeInTheDocument();
    expect(within(deliveries).getByText('Dead-lettered')).toBeInTheDocument();
    expect(within(deliveries).getByText('social is down')).toBeInTheDocument();
    expect(within(deliveries).getByText('4 attempts')).toBeInTheDocument();
    expect(within(details).getByText('Final status')).toBeInTheDocument();
  });

  /** Checks that an unpublished clip skips the delivery lookup and says why. */
  it('does not look up deliveries before a clip is published', async () => {
    const api = fakeApi({ clips: [clip({ id: 'r1', title: 'Slap shot', status: 'ready', allowedTransitions: ['published', 'failed'] })] });
    render(<App api={api} now={() => NOW} />);

    await userEvent.click(await screen.findByRole('button', { name: 'Slap shot' }));

    const details = await screen.findByRole('region', { name: 'Slap shot' });
    expect(within(details).getByText('Not published yet, so nothing has been sent.')).toBeInTheDocument();
    expect(within(details).getByText('Published, Failed')).toBeInTheDocument();
    expect(api.deliveries).not.toHaveBeenCalled();
  });

  /** Checks that a failed clip shows the reason it failed. */
  it('shows why a clip failed', async () => {
    render(
      <App
        api={fakeApi({ clips: [clip({ title: 'Bad file', status: 'failed', failureReason: 'Corrupt upload', allowedTransitions: ['received'] })] })}
        now={() => NOW}
      />,
    );

    await userEvent.click(await screen.findByRole('button', { name: 'Bad file' }));

    expect(await screen.findByText('Corrupt upload')).toBeInTheDocument();
  });

  /** Checks that a down distribution-service only hides the deliveries, not the clip. */
  it('keeps the history when deliveries cannot be read', async () => {
    const api = fakeApi({
      clips: [clip({ id: 'p2', title: 'Ace', status: 'published', allowedTransitions: [] })],
      history: { p2: [{ from: null, to: 'received', reason: null, at: '2026-12-05T14:00:00Z' }] },
    });
    api.deliveries.mockRejectedValue(new ApiError('distribution-service', 0, 'distribution-service could not be reached.'));
    render(<App api={api} now={() => NOW} />);

    await userEvent.click(await screen.findByRole('button', { name: 'Ace' }));

    const details = await screen.findByRole('region', { name: 'Ace' });
    expect(await within(details).findByText('distribution-service could not be reached.')).toBeInTheDocument();
    expect(within(details).getByRole('list', { name: 'Status history' })).toBeInTheDocument();
  });

  /** Checks that Close and the Escape key both close the details. */
  it('closes with the Close button or Escape', async () => {
    render(<App api={fakeApi({ clips: [clip({ title: 'Ace' })] })} now={() => NOW} />);

    await userEvent.click(await screen.findByRole('button', { name: 'Ace' }));
    await userEvent.click(await screen.findByRole('button', { name: 'Close details' }));
    expect(screen.queryByRole('region', { name: 'Ace' })).not.toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Ace' }));
    await screen.findByRole('region', { name: 'Ace' });
    await userEvent.keyboard('{Escape}');
    expect(screen.queryByRole('region', { name: 'Ace' })).not.toBeInTheDocument();
  });
});

describe('when asset-api is down', () => {
  /** Checks that a failed load says what failed and that Try again recovers. */
  it('shows the error and retries', async () => {
    const api = fakeApi({ clips: [clip({ title: 'Back again' })] });
    api.listClips.mockRejectedValueOnce(new ApiError('asset-api', 0, 'asset-api could not be reached.'));
    render(<App api={api} now={() => NOW} refreshMs={0} />);

    expect(await screen.findByText('asset-api could not be reached.')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Try again' }));

    expect(await screen.findByRole('button', { name: 'Back again' })).toBeInTheDocument();
  });
});

describe('refreshing', () => {
  /** Checks that the list reloads on its own so new clips appear without a click. */
  it('reloads the list on a timer', async () => {
    const api = fakeApi({ clips: [clip({ title: 'First' })] });
    render(<App api={api} now={() => NOW} refreshMs={50} />);
    await screen.findByRole('button', { name: 'First' });

    await waitFor(() => expect(api.listClips.mock.calls.length).toBeGreaterThanOrEqual(3));
  });
});
