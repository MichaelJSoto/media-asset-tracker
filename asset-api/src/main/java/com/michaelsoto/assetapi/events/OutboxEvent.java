/*
 * Programmer: Michael Soto
 * Date: 2026-12-04
 * Version: 0.6.0
 * Intent: One row of the outbox: an event waiting to be sent to Kafka, or already sent.
 * Decision: The payload is stored as the exact JSON text that will be sent, so the relay
 *           never rebuilds it and what was saved is what goes out. Failures are counted
 *           and the last error kept, so a stuck event is easy to spot in the database.
 */
package com.michaelsoto.assetapi.events;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "outbox_events")
public class OutboxEvent {

    /** Longest error text kept, matching the column. */
    static final int MAX_ERROR_LENGTH = 500;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false, unique = true)
    private UUID eventId;

    @Column(name = "clip_id", nullable = false)
    private UUID clipId;

    @Column(nullable = false, length = 100)
    private String topic;

    @Column(name = "event_key", nullable = false, length = 100)
    private String eventKey;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String payload;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "last_error", length = MAX_ERROR_LENGTH)
    private String lastError;

    /** Required by JPA; application code uses the public constructor. */
    protected OutboxEvent() {
    }

    /**
     * Creates an unsent event.
     *
     * @param eventId   the event's unique id
     * @param clipId    the clip it is about
     * @param topic     the Kafka topic to send it to
     * @param eventKey  the Kafka message key
     * @param payload   the JSON to send
     * @param createdAt when it was recorded
     */
    public OutboxEvent(UUID eventId, UUID clipId, String topic, String eventKey, String payload, Instant createdAt) {
        this.eventId = eventId;
        this.clipId = clipId;
        this.topic = topic;
        this.eventKey = eventKey;
        this.payload = payload;
        this.createdAt = createdAt;
    }

    /**
     * Marks the event as delivered to Kafka.
     *
     * @param when the time Kafka acknowledged it
     */
    public void markSent(Instant when) {
        this.attempts++;
        this.sentAt = when;
        this.lastError = null;
    }

    /**
     * Records a failed send so the relay tries again later.
     *
     * @param error what went wrong; cut to the column size
     */
    public void recordFailure(String error) {
        this.attempts++;
        String text = error == null ? "unknown error" : error;
        this.lastError = text.length() > MAX_ERROR_LENGTH ? text.substring(0, MAX_ERROR_LENGTH) : text;
    }

    /** @return the database id, which also sets the send order */
    public Long getId() {
        return id;
    }

    /** @return the event's unique id */
    public UUID getEventId() {
        return eventId;
    }

    /** @return the clip the event is about */
    public UUID getClipId() {
        return clipId;
    }

    /** @return the Kafka topic */
    public String getTopic() {
        return topic;
    }

    /** @return the Kafka message key */
    public String getEventKey() {
        return eventKey;
    }

    /** @return the JSON payload */
    public String getPayload() {
        return payload;
    }

    /** @return when the event was recorded */
    public Instant getCreatedAt() {
        return createdAt;
    }

    /** @return when Kafka acknowledged it, or null while unsent */
    public Instant getSentAt() {
        return sentAt;
    }

    /** @return how many sends were tried */
    public int getAttempts() {
        return attempts;
    }

    /** @return the last send error, or null */
    public String getLastError() {
        return lastError;
    }
}
