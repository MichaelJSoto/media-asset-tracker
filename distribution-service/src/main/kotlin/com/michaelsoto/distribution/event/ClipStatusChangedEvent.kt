/*
 * Programmer: Michael Soto
 * Date: 2026-12-04
 * Version: 0.5.0
 * Intent: The clip status event as distribution-service reads it from Kafka.
 * Decision: Its own copy of the event shape instead of a shared library with asset-api,
 *           so the two services can be built and released separately; the eventType and
 *           schemaVersion fields are the contract between them. Statuses stay as text,
 *           so a new status in asset-api never breaks this service; only "published"
 *           means anything here. Unknown fields are ignored, so asset-api can add a
 *           field without a release of this service.
 */
package com.michaelsoto.distribution.event

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import java.time.Instant
import java.util.UUID

/** One status change for one clip, as published by asset-api. */
@JsonIgnoreProperties(ignoreUnknown = true)
data class ClipStatusChangedEvent(
    val eventId: UUID,
    val eventType: String,
    val schemaVersion: Int,
    val clipId: UUID,
    val fromStatus: String?,
    val toStatus: String,
    val reason: String?,
    val title: String,
    val sport: String,
    val occurredAt: Instant,
) {
    /** True when this move made the clip public, which is when it must be distributed. */
    fun isPublished(): Boolean = toStatus == PUBLISHED

    companion object {
        /** The only event type this service understands. */
        const val TYPE = "clip.status-changed"

        /** The schema version this service was written against. */
        const val SUPPORTED_SCHEMA_VERSION = 1

        /** The status that triggers distribution. */
        const val PUBLISHED = "published"
    }
}
