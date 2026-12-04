/*
 * Programmer: Michael Soto
 * Date: 2026-12-03
 * Version: 0.4.0
 * Intent: Turns a clip's status change into an outbox row, ready for the relay to send.
 * Decision: It only writes to the database; it never talks to Kafka. It must run inside
 *           the caller's transaction (Propagation.MANDATORY), so the event is saved with
 *           the status change or not at all, and a call outside a transaction fails fast
 *           instead of quietly saving an event on its own.
 */
package com.michaelsoto.assetapi.events;

import java.time.Instant;

import com.michaelsoto.assetapi.clip.Clip;
import com.michaelsoto.assetapi.clip.ClipStatus;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.json.JsonMapper;

@Component
public class ClipEventRecorder {

    private final OutboxEventRepository outbox;
    private final JsonMapper json;
    private final EventsProperties properties;

    /**
     * Creates the recorder.
     *
     * @param outbox     outbox storage
     * @param json       the application's JSON mapper, so events match the API's formats
     * @param properties event settings, for the topic name
     */
    public ClipEventRecorder(OutboxEventRepository outbox, JsonMapper json, EventsProperties properties) {
        this.outbox = outbox;
        this.json = json;
        this.properties = properties;
    }

    /**
     * Records that a clip moved from one status to another.
     *
     * @param clip       the clip after the move
     * @param fromStatus where it was, or null when it first arrives
     * @param toStatus   where it is now
     * @param reason     why, or null
     * @param occurredAt when the move happened
     * @return the event that was recorded
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public ClipStatusChangedEvent statusChanged(
            Clip clip, ClipStatus fromStatus, ClipStatus toStatus, String reason, Instant occurredAt) {
        ClipStatusChangedEvent event = ClipStatusChangedEvent.of(clip, fromStatus, toStatus, reason, occurredAt);
        outbox.save(new OutboxEvent(
                event.eventId(),
                clip.getId(),
                properties.topic(),
                clip.getId().toString(),
                json.writeValueAsString(event),
                occurredAt));
        return event;
    }
}
