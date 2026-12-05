/*
 * Programmer: Michael Soto
 * Date: 2026-12-04
 * Version: 0.5.0
 * Intent: Unit tests for EventParser: what it accepts and what it sends to the dead-letter topic.
 * Decision: Plain JUnit with a hand-built JsonMapper, no Spring and no Docker, so these
 *           run in milliseconds and pin the event contract with asset-api.
 */
package com.michaelsoto.distribution.event

import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EventParserTest {

    private val parser = EventParser(JsonMapper.builder().addModule(KotlinModule.Builder().build()).build())

    private val eventId = UUID.randomUUID()
    private val clipId = UUID.randomUUID()

    /** Builds an event message the way asset-api writes it, with fields that can be swapped. */
    private fun message(
        eventType: String = "clip.status-changed",
        schemaVersion: Int = 1,
        fromStatus: String? = "ready",
        extra: String = "",
    ) = """
        {"eventId":"$eventId","eventType":"$eventType","schemaVersion":$schemaVersion,
         "clipId":"$clipId","fromStatus":${fromStatus?.let { "\"$it\"" } ?: "null"},"toStatus":"published",
         "reason":null,"title":"Buzzer beater","sport":"basketball",
         "occurredAt":"2026-12-04T18:30:00Z"$extra}
    """.trimIndent()

    /** Checks that a normal event is read field by field. */
    @Test
    fun parsesAValidEvent() {
        val event = parser.parse(message())

        assertEquals(eventId, event.eventId)
        assertEquals(clipId, event.clipId)
        assertEquals("ready", event.fromStatus)
        assertEquals("Buzzer beater", event.title)
        assertTrue(event.isPublished())
    }

    /** Checks that a first event, with no previous status, is accepted. */
    @Test
    fun acceptsANullFromStatus() {
        assertNull(parser.parse(message(fromStatus = null)).fromStatus)
    }

    /** Checks that a field asset-api adds later does not break this service. */
    @Test
    fun ignoresUnknownFields() {
        assertEquals(eventId, parser.parse(message(extra = ""","league":"NBA"""")).eventId)
    }

    /** Checks that text that is not JSON is rejected. */
    @Test
    fun rejectsTextThatIsNotJson() {
        assertFailsWith<InvalidEventException> { parser.parse("not json") }
    }

    /** Checks that an empty message is rejected. */
    @Test
    fun rejectsAnEmptyMessage() {
        assertFailsWith<InvalidEventException> { parser.parse(null) }
        assertFailsWith<InvalidEventException> { parser.parse("  ") }
    }

    /** Checks that JSON missing a required field is rejected. */
    @Test
    fun rejectsAMissingField() {
        assertFailsWith<InvalidEventException> { parser.parse("""{"eventId":"$eventId"}""") }
    }

    /** Checks that another kind of event is rejected instead of guessed at. */
    @Test
    fun rejectsAnUnknownEventType() {
        val ex = assertFailsWith<InvalidEventException> { parser.parse(message(eventType = "clip.deleted")) }
        assertTrue("clip.deleted" in ex.message!!)
    }

    /** Checks that a newer schema version is rejected instead of guessed at. */
    @Test
    fun rejectsAnUnsupportedSchemaVersion() {
        assertFailsWith<InvalidEventException> { parser.parse(message(schemaVersion = 2)) }
    }
}
