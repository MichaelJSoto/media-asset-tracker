/*
 * Programmer: Michael Soto
 * Date: 2026-12-04
 * Version: 0.5.0
 * Intent: Sends one published clip to one destination, such as the website or the app.
 * Decision: An interface, so the delivery logic does not care how a destination is
 *           reached, and tests can swap in a client that fails on purpose. The built-in
 *           SimulatedDestinationClient only logs, because the real destinations are out
 *           of scope for this project; it can be told to fail named destinations so the
 *           retry and dead-letter path can be shown in a demo.
 */
package com.michaelsoto.distribution.delivery

import com.michaelsoto.distribution.config.DistributionProperties
import com.michaelsoto.distribution.event.ClipStatusChangedEvent
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

/** Thrown when a destination cannot take a clip right now; the send is worth retrying. */
class DestinationUnavailableException(message: String) : RuntimeException(message)

/** Sends clips to destinations. */
fun interface DestinationClient {
    /**
     * Sends one clip to one destination.
     *
     * @param destination the destination name
     * @param event the published event, which carries the clip's id, title and sport
     * @throws DestinationUnavailableException if the destination did not accept it
     */
    fun send(destination: String, event: ClipStatusChangedEvent)
}

@Component
class SimulatedDestinationClient(private val properties: DistributionProperties) : DestinationClient {

    private val log = LoggerFactory.getLogger(javaClass)

    /** Logs the send, or fails if this destination is set to fail in distribution.simulated-failures. */
    override fun send(destination: String, event: ClipStatusChangedEvent) {
        if (destination in properties.simulatedFailures) {
            throw DestinationUnavailableException("$destination is unavailable (simulated)")
        }
        log.info("Sent clip {} \"{}\" to {}", event.clipId, event.title, destination)
    }
}
