/*
 * Programmer: Michael Soto
 * Date: 2026-12-04
 * Version: 0.5.0
 * Intent: A destination client for tests that records every send and fails on demand.
 * Decision: Failures are set per clip and destination, so tests running in the same
 *           application never trip over each other's failures.
 */
package com.michaelsoto.distribution.delivery

import com.michaelsoto.distribution.event.ClipStatusChangedEvent
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

class ControllableDestinationClient : DestinationClient {

    /** Every successful send, as clip id and destination. */
    val sent: MutableList<Pair<UUID, String>> = CopyOnWriteArrayList()

    /** Clip and destination pairs that should fail, with how many more times. */
    private val failures = ConcurrentHashMap<Pair<UUID, String>, Int>()

    /**
     * Makes sends of one clip to one destination fail.
     *
     * @param clipId the clip
     * @param destination the destination
     * @param times how many sends should fail before it works again
     */
    fun failFor(clipId: UUID, destination: String, times: Int = Int.MAX_VALUE) {
        failures[clipId to destination] = times
    }

    /** Fails if a failure is set for this clip and destination, otherwise records the send. */
    override fun send(destination: String, event: ClipStatusChangedEvent) {
        val key = event.clipId to destination
        val left = failures[key]
        if (left != null && left > 0) {
            failures[key] = left - 1
            throw DestinationUnavailableException("$destination is down (test)")
        }
        sent += key
    }
}
