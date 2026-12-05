/*
 * Programmer: Michael Soto
 * Date: 2026-12-04
 * Version: 0.6.0
 * Intent: Decides what one clip status event means for distribution and carries it out.
 * Decision: Only a move to "published" is sent anywhere; every other status is just
 *           marked as handled. An event already in processed_events is skipped, because
 *           Kafka can deliver the same message twice. Each destination is tried in turn
 *           and the outcome is written down before moving on; destinations that already
 *           succeeded are skipped on a retry, so a flaky destination never makes the
 *           others receive the clip twice. If any destination fails, it throws
 *           DeliveryFailedException so the Kafka error handler retries the whole event,
 *           and the event is only marked processed once every destination has it.
 *           Metrics count events by result and sends by destination and outcome, and time
 *           each send, so a dashboard shows which destination is slow or failing. The
 *           clip and event ids go into the logging context while an event is handled,
 *           so every log line about it can be found by clip.
 */
package com.michaelsoto.distribution.delivery

import com.michaelsoto.distribution.config.DistributionProperties
import com.michaelsoto.distribution.event.ClipStatusChangedEvent
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Timer
import org.slf4j.LoggerFactory
import org.slf4j.MDC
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
    private val metrics: MeterRegistry,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * Handles one event.
     *
     * @param event a parsed, supported event
     * @throws DeliveryFailedException if a destination failed and the event should be retried
     */
    fun handle(event: ClipStatusChangedEvent) {
        MDC.putCloseable("clipId", event.clipId.toString()).use {
            MDC.putCloseable("eventId", event.eventId.toString()).use {
                if (deliveries.isProcessed(event.eventId)) {
                    log.debug("Skipping event {}: already processed", event.eventId)
                    countEvent("duplicate")
                    return
                }
                if (event.isPublished()) {
                    distribute(event)
                }
                deliveries.markProcessed(event.eventId, event.clipId, event.toStatus, Instant.now(clock))
                countEvent(if (event.isPublished()) "distributed" else "ignored")
            }
        }
    }

    /**
     * Counts one handled event.
     *
     * @param result distributed, ignored (not a publish) or duplicate
     */
    private fun countEvent(result: String) {
        metrics.counter("distribution.events.processed", "result", result).increment()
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
            val sample = Timer.start(metrics)
            try {
                client.send(destination, event)
                sample.stop(metrics.timer("distribution.send", "destination", destination, "outcome", "sent"))
                metrics.counter("distribution.deliveries", "destination", destination, "outcome", "sent").increment()
                deliveries.recordAttempt(
                    event.eventId, event.clipId, destination, DeliveryStatus.SENT, null, Instant.now(clock),
                )
            } catch (ex: RuntimeException) {
                sample.stop(metrics.timer("distribution.send", "destination", destination, "outcome", "failed"))
                metrics.counter("distribution.deliveries", "destination", destination, "outcome", "failed").increment()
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
