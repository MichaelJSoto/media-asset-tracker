/*
 * Programmer: Michael Soto
 * Date: 2026-12-04
 * Version: 0.5.0
 * Intent: Turns a raw Kafka message into a ClipStatusChangedEvent, or rejects it.
 * Decision: The listener receives plain strings and parses them here, so a broken
 *           message becomes a clear InvalidEventException instead of a deserializer
 *           failure deep inside the Kafka client. That exception is marked as not worth
 *           retrying, so a bad message goes straight to the dead-letter topic instead of
 *           being tried again and again. Unknown event types and newer schema versions
 *           are rejected the same way, so this service never guesses at a format.
 */
package com.michaelsoto.distribution.event

import org.springframework.stereotype.Component
import tools.jackson.core.JacksonException
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.readValue

/** Thrown when a message can never be processed, however many times it is retried. */
class InvalidEventException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

@Component
class EventParser(private val json: JsonMapper) {

    /**
     * Parses and checks one message.
     *
     * @param payload the message value from Kafka
     * @return the event
     * @throws InvalidEventException if the message is not a supported clip status event
     */
    fun parse(payload: String?): ClipStatusChangedEvent {
        if (payload.isNullOrBlank()) {
            throw InvalidEventException("Message has no body")
        }
        val event = try {
            json.readValue<ClipStatusChangedEvent>(payload)
        } catch (ex: JacksonException) {
            throw InvalidEventException("Message is not a valid clip status event: ${ex.originalMessage}", ex)
        }
        if (event.eventType != ClipStatusChangedEvent.TYPE) {
            throw InvalidEventException("Unsupported eventType '${event.eventType}'")
        }
        if (event.schemaVersion != ClipStatusChangedEvent.SUPPORTED_SCHEMA_VERSION) {
            throw InvalidEventException("Unsupported schemaVersion ${event.schemaVersion}")
        }
        return event
    }
}
