/*
 * Programmer: Michael Soto
 * Date: 2026-12-03
 * Version: 0.4.0
 * Intent: The message asset-api sends to Kafka every time a clip's status changes.
 * Decision: A record with an explicit eventType and schemaVersion, so consumers can
 *           check what they received and the shape can grow later without breaking
 *           them. eventId lets a consumer drop duplicates, because delivery is at
 *           least once. Title and sport ride along so a consumer can act on the event
 *           without calling back into the API.
 */
package com.michaelsoto.assetapi.events;

import java.time.Instant;
import java.util.UUID;

import com.michaelsoto.assetapi.clip.Clip;
import com.michaelsoto.assetapi.clip.ClipStatus;

/**
 * One status change, as published to the clip-status-changed topic.
 *
 * @param eventId       unique id of this event, for de-duplication
 * @param eventType     always {@value #TYPE}
 * @param schemaVersion version of this JSON shape
 * @param clipId        the clip that moved; also the Kafka message key
 * @param fromStatus    where it was, or null when the clip first arrives
 * @param toStatus      where it is now
 * @param reason        why, or null
 * @param title         the clip's title at the time of the move
 * @param sport         the clip's sport at the time of the move
 * @param occurredAt    when the move happened
 */
public record ClipStatusChangedEvent(
        UUID eventId,
        String eventType,
        int schemaVersion,
        UUID clipId,
        ClipStatus fromStatus,
        ClipStatus toStatus,
        String reason,
        String title,
        String sport,
        Instant occurredAt) {

    /** The eventType value every event of this kind carries. */
    public static final String TYPE = "clip.status-changed";

    /** The current version of this JSON shape. */
    public static final int SCHEMA_VERSION = 1;

    /**
     * Builds the event for one move of a clip, with a fresh event id.
     *
     * @param clip       the clip after the move
     * @param fromStatus where it was, or null when it first arrives
     * @param toStatus   where it is now
     * @param reason     why, or null
     * @param occurredAt when the move happened
     * @return the event
     */
    public static ClipStatusChangedEvent of(
            Clip clip, ClipStatus fromStatus, ClipStatus toStatus, String reason, Instant occurredAt) {
        return new ClipStatusChangedEvent(
                UUID.randomUUID(), TYPE, SCHEMA_VERSION, clip.getId(), fromStatus, toStatus, reason,
                clip.getTitle(), clip.getSport(), occurredAt);
    }
}
