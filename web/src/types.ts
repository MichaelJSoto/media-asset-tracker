/*
 * Programmer: Michael Soto
 * Date: 2026-12-05
 * Version: 0.7.0
 * Intent: The shapes the two services return, as the page uses them.
 * Decision: Written by hand to match asset-api's ClipDtos and distribution-service's
 *           Delivery, field for field. Times stay ISO-8601 strings, as they arrive, and are
 *           only turned into dates where they are shown.
 */

/** Where a clip is in its life, lowercase as asset-api sends it. */
export type ClipStatus = 'received' | 'processing' | 'ready' | 'published' | 'failed';

/** Every status, in the order a clip normally moves through them. */
export const STATUSES: readonly ClipStatus[] = ['received', 'processing', 'ready', 'published', 'failed'];

/** One clip, as GET /api/v1/clips returns it. */
export interface Clip {
  id: string;
  title: string;
  sport: string;
  event: string | null;
  durationSeconds: number;
  source: string;
  status: ClipStatus;
  failureReason: string | null;
  allowedTransitions: ClipStatus[];
  createdAt: string;
  updatedAt: string;
}

/** One page of clips with where it sits in the full list. */
export interface ClipPage {
  content: Clip[];
  page: { number: number; size: number; totalElements: number; totalPages: number };
}

/** One row of a clip's status history; from is null for the first row. */
export interface StatusChange {
  from: ClipStatus | null;
  to: ClipStatus;
  reason: string | null;
  at: string;
}

/** Where one delivery of a published clip stands, as distribution-service sends it. */
export type DeliveryStatus = 'SENT' | 'FAILED' | 'DEAD_LETTERED';

/** One delivery of a published clip to one destination. */
export interface Delivery {
  eventId: string;
  clipId: string;
  destination: string;
  status: DeliveryStatus;
  attempts: number;
  lastError: string | null;
  updatedAt: string;
}
