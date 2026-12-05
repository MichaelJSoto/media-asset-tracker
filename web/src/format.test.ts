/*
 * Programmer: Michael Soto
 * Date: 2026-12-05
 * Version: 0.7.0
 * Intent: Unit tests for the text the page shows for durations, times and statuses.
 * Decision: Every test passes a fixed "now", so the relative times never depend on when
 *           the tests run.
 */
import { describe, expect, it } from 'vitest';
import { formatDuration, formatRelative, statusLabel } from './format';

const NOW = new Date('2026-12-05T15:00:00Z');

describe('formatDuration', () => {
  /** Checks that short clips read as minutes and seconds. */
  it('shows minutes and seconds under an hour', () => {
    expect(formatDuration(5)).toBe('0:05');
    expect(formatDuration(45)).toBe('0:45');
    expect(formatDuration(723)).toBe('12:03');
  });

  /** Checks that long clips gain an hours part. */
  it('adds hours from one hour up', () => {
    expect(formatDuration(3600)).toBe('1:00:00');
    expect(formatDuration(3723)).toBe('1:02:03');
  });
});

describe('formatRelative', () => {
  /** Checks that anything under a minute old reads as just now, including clock skew. */
  it('says just now for the last minute and for times slightly in the future', () => {
    expect(formatRelative('2026-12-05T14:59:30Z', NOW)).toBe('just now');
    expect(formatRelative('2026-12-05T15:00:20Z', NOW)).toBe('just now');
  });

  /** Checks minutes, hours and days, each rounded down. */
  it('counts minutes, hours and days', () => {
    expect(formatRelative('2026-12-05T14:55:00Z', NOW)).toBe('5 min ago');
    expect(formatRelative('2026-12-05T12:00:00Z', NOW)).toBe('3 h ago');
    expect(formatRelative('2026-12-04T15:00:00Z', NOW)).toBe('1 day ago');
    expect(formatRelative('2026-12-01T15:00:00Z', NOW)).toBe('4 days ago');
  });

  /** Checks that anything a week or older shows its date instead. */
  it('shows the date from a week back', () => {
    expect(formatRelative('2026-11-28T15:00:00Z', NOW)).toBe('Nov 28');
  });
});

describe('statusLabel', () => {
  /** Checks that every status reads as a capitalized word. */
  it('capitalizes the status', () => {
    expect(statusLabel('received')).toBe('Received');
    expect(statusLabel('published')).toBe('Published');
  });
});
