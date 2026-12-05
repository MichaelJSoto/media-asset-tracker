/*
 * Programmer: Michael Soto
 * Date: 2026-12-04
 * Version: 0.5.0
 * Intent: Reads and writes the processed_events and deliveries tables.
 * Decision: Plain SQL through Spring's JdbcClient, so every query is visible in one
 *           place. Writes are upserts on (event_id, destination): the first try inserts
 *           the row and every retry updates it, adding one to attempts. Each write
 *           commits on its own, so a failed send is on record even though the listener
 *           then throws to trigger a retry.
 */
package com.michaelsoto.distribution.delivery

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

@Repository
class DeliveryRepository(private val jdbc: JdbcClient) {

    /**
     * Checks whether an event was already handled.
     *
     * @param eventId the event id from the message
     * @return true if it is in processed_events
     */
    fun isProcessed(eventId: UUID): Boolean =
        jdbc.sql("SELECT COUNT(*) FROM processed_events WHERE event_id = :eventId")
            .param("eventId", eventId)
            .query(Long::class.java)
            .single() > 0

    /**
     * Records that an event is fully handled; a second call for the same event does nothing.
     *
     * @param eventId the event id
     * @param clipId the clip it is about
     * @param toStatus the status it moved to
     * @param now when it finished
     */
    fun markProcessed(eventId: UUID, clipId: UUID, toStatus: String, now: Instant) {
        jdbc.sql(
            """
            INSERT INTO processed_events (event_id, clip_id, to_status, processed_at)
            VALUES (:eventId, :clipId, :toStatus, :now)
            ON CONFLICT (event_id) DO NOTHING
            """.trimIndent(),
        )
            .param("eventId", eventId)
            .param("clipId", clipId)
            .param("toStatus", toStatus)
            .param("now", Timestamp.from(now))
            .update()
    }

    /**
     * Destinations this event already reached, so a retry skips them.
     *
     * @param eventId the event id
     * @return destination names with status SENT
     */
    fun sentDestinations(eventId: UUID): Set<String> =
        jdbc.sql("SELECT destination FROM deliveries WHERE event_id = :eventId AND status = 'SENT'")
            .param("eventId", eventId)
            .query(String::class.java)
            .list()
            .filterNotNull()
            .toSet()

    /**
     * Records one try at one destination, counting it as an attempt.
     *
     * @param eventId the event id
     * @param clipId the clip
     * @param destination where it was sent
     * @param status SENT or FAILED
     * @param error the failure message for FAILED, or null
     * @param now when the try finished
     */
    fun recordAttempt(
        eventId: UUID,
        clipId: UUID,
        destination: String,
        status: DeliveryStatus,
        error: String?,
        now: Instant,
    ) {
        jdbc.sql(
            """
            INSERT INTO deliveries (event_id, clip_id, destination, status, attempts, last_error, updated_at)
            VALUES (:eventId, :clipId, :destination, :status, 1, :error, :now)
            ON CONFLICT (event_id, destination) DO UPDATE
               SET status = EXCLUDED.status,
                   attempts = deliveries.attempts + 1,
                   last_error = EXCLUDED.last_error,
                   updated_at = EXCLUDED.updated_at
            """.trimIndent(),
        )
            .param("eventId", eventId)
            .param("clipId", clipId)
            .param("destination", destination)
            .param("status", status.name)
            .param("error", error?.take(MAX_ERROR_LENGTH))
            .param("now", Timestamp.from(now))
            .update()
    }

    /**
     * Marks every still-failing delivery of an event as dead-lettered.
     *
     * @param eventId the event that was moved to the dead-letter topic
     * @param now when that happened
     * @return how many rows changed
     */
    fun markDeadLettered(eventId: UUID, now: Instant): Int =
        jdbc.sql(
            """
            UPDATE deliveries SET status = 'DEAD_LETTERED', updated_at = :now
             WHERE event_id = :eventId AND status = 'FAILED'
            """.trimIndent(),
        )
            .param("eventId", eventId)
            .param("now", Timestamp.from(now))
            .update()

    /**
     * Every delivery for one clip, oldest first.
     *
     * @param clipId the clip
     * @return its deliveries
     */
    fun findByClipId(clipId: UUID): List<Delivery> =
        jdbc.sql(
            """
            SELECT event_id, clip_id, destination, status, attempts, last_error, updated_at
              FROM deliveries WHERE clip_id = :clipId ORDER BY id
            """.trimIndent(),
        )
            .param("clipId", clipId)
            .query { rs, _ -> toDelivery(rs) }
            .list()

    /**
     * Maps one result row to a Delivery.
     *
     * @param rs the row
     * @return the delivery
     */
    private fun toDelivery(rs: ResultSet) = Delivery(
        eventId = rs.getObject("event_id", UUID::class.java),
        clipId = rs.getObject("clip_id", UUID::class.java),
        destination = rs.getString("destination"),
        status = DeliveryStatus.valueOf(rs.getString("status")),
        attempts = rs.getInt("attempts"),
        lastError = rs.getString("last_error"),
        updatedAt = rs.getTimestamp("updated_at").toInstant(),
    )

    private companion object {
        /** Matches the last_error column width. */
        const val MAX_ERROR_LENGTH = 500
    }
}
