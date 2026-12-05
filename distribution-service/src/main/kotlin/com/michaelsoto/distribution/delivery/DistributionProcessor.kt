/*
 * Programmer: Michael Soto
 * Date: 2026-12-04
 * Version: 0.5.0
 * Intent: Decides what one clip status event means for distribution and carries it out.
 * Decision: Only a move to "published" is sent anywhere; every other status is just
 *           marked as handled. An event already in processed_events is skipped, because
 *           Kafka can deliver the same message twice. Each destination is tried in turn
 *           and the outcome is written down before moving on; destinations that already
 *           succeeded are skipped on a retry, so a flaky destination never makes the
 *           others receive the clip twice. If any destination fails, it throws
 *           DeliveryFailedException so the Kafka error handler retries the whole event,
 *           and the event is only marked processed once every destination has it.
 */
package com.michaelsoto.distribution.delivery

import com.michaelsoto.distribution.config.DistributionProperties
import com.michaelsoto.distribution.event.ClipStatusChangedEvent
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Instant
import java.util.UUID

/** Thrown when one or more destinations failed; the event should be retried. */
class DeliveryFailedException(val eventId: UUID, failed: Collection<String>) :
    RuntimeException("Delivery of event $eventId failed for: ${failed.joinToString()}")

@Service
class DistributionProcessor(
    private val deliveries: DeliveryRepository,
    private val client: DestinationClient,
    private val properties: DistributionProperties,
    private val clock: Clock,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * Handles one event.
     *
     * @param event a parsed, supported event
     * @throws DeliveryFailedException if a destination failed and the event should be retried
     */
    fun handle(event: ClipStatusChangedEvent) {
        if (deliveries.isProcessed(event.eventId)) {
            log.debug("Skipping event {}: already processed", event.eventId)
            return
        }
        if (event.isPublished()) {
            distribute(event)
        }
        deliveries.markProcessed(event.eventId, event.clipId, event.toStatus, Instant.now(clock))
    }

    /**
     * Sends a published clip to every destination that does not have it yet.
     *
     * @param event the published event
     * @throws DeliveryFailedException if any destination failed
     */
    private fun distribute(event: ClipStatusChangedEvent) {
        val alreadySent = deliveries.sentDestinations(event.eventId)
        val failed = mutableListOf<String>()
        for (destination in properties.destinations) {
            if (destination in alreadySent) continue
            try {
                client.send(destination, event)
                deliveries.recordAttempt(
                    event.eventId, event.clipId, destination, DeliveryStatus.SENT, null, Instant.now(clock),
                )
            } catch (ex: RuntimeException) {
                val error = "${ex.javaClass.simpleName}: ${ex.message}"
                deliveries.recordAttempt(
                    event.eventId, event.clipId, destination, DeliveryStatus.FAILED, error, Instant.now(clock),
                )
                log.warn("Could not send clip {} to {}: {}", event.clipId, destination, error)
                failed += destination
            }
        }
        if (failed.isNotEmpty()) {
            throw DeliveryFailedException(event.eventId, failed)
        }
    }
}
