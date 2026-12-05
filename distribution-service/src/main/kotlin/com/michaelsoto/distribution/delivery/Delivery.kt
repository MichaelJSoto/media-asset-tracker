/*
 * Programmer: Michael Soto
 * Date: 2026-12-04
 * Version: 0.5.0
 * Intent: One attempt record: a published clip sent, or failing to send, to one destination.
 * Decision: A plain data class that mirrors a deliveries row, read and written with SQL
 *           through DeliveryRepository instead of an ORM. The status is an enum here and
 *           text in the database, with a CHECK constraint keeping the two in step.
 */
package com.michaelsoto.distribution.delivery

import java.time.Instant
import java.util.UUID

/** Where a delivery stands. */
enum class DeliveryStatus {
    /** The destination accepted the clip. */
    SENT,

    /** The last try failed; the event is still being retried. */
    FAILED,

    /** Every retry failed and the event was moved to the dead-letter topic. */
    DEAD_LETTERED,
}

/**
 * One delivery row.
 *
 * @property eventId the event that triggered it
 * @property clipId the clip that was published
 * @property destination where it was sent, for example web
 * @property status where it stands
 * @property attempts how many times it was tried
 * @property lastError the most recent failure, or null
 * @property updatedAt when it last changed
 */
data class Delivery(
    val eventId: UUID,
    val clipId: UUID,
    val destination: String,
    val status: DeliveryStatus,
    val attempts: Int,
    val lastError: String?,
    val updatedAt: Instant,
)
