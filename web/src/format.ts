/*
 * Programmer: Michael Soto
 * Date: 2026-12-05
 * Version: 0.7.0
 * Intent: Turns durations, times and statuses into the short text the page shows.
 * Decision: Plain functions with no React in them, so they are tested on their own.
 *           Recent times read as "5 min ago" because on a list that refreshes itself the
 *           question is how fresh a clip is; from a week back the date says more. The
 *           exact time stays one hover away (see formatExact).
 */
import type { ClipStatus } from './types';

/**
 * Formats a length in seconds the way video players do.
 *
 * @param seconds the length, a whole number of seconds
 * @returns "m:ss" under an hour, "h:mm:ss" from an hour up
 */
export function formatDuration(seconds: number): string {
  const h = Math.floor(seconds / 3600);
  const m = Math.floor((seconds % 3600) / 60);
  const s = seconds % 60;
  const pad = (n: number) => String(n).padStart(2, '0');
  return h > 0 ? `${h}:${pad(m)}:${pad(s)}` : `${m}:${pad(s)}`;
}

/**
 * Says how long ago something happened.
 *
 * @param iso the moment, as an ISO-8601 string
 * @param now the current moment, passed in so tests can fix it
 * @returns "just now", "5 min ago", "3 h ago", "2 days ago", or the date from a week back
 */
export function formatRelative(iso: string, now: Date = new Date()): string {
  const when = new Date(iso);
  const minutes = Math.floor((now.getTime() - when.getTime()) / 60_000);
  if (minutes < 1) return 'just now';
  if (minutes < 60) return `${minutes} min ago`;
  const hours = Math.floor(minutes / 60);
  if (hours < 24) return `${hours} h ago`;
  const days = Math.floor(hours / 24);
  if (days < 7) return days === 1 ? '1 day ago' : `${days} days ago`;
  return when.toLocaleDateString('en-US', { month: 'short', day: 'numeric' });
}

/**
 * Formats a moment in full, for a tooltip or a history row.
 *
 * @param iso the moment, as an ISO-8601 string
 * @returns for example "Dec 5, 3:04:05 PM" in the viewer's own time zone
 */
export function formatExact(iso: string): string {
  return new Date(iso).toLocaleString('en-US', {
    month: 'short',
    day: 'numeric',
    hour: 'numeric',
    minute: '2-digit',
    second: '2-digit',
  });
}

/**
 * Names a status for people.
 *
 * @param status the status as the API sends it
 * @returns the same word, capitalized
 */
export function statusLabel(status: ClipStatus): string {
  return status.charAt(0).toUpperCase() + status.slice(1);
}
