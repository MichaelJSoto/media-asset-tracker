/*
 * Programmer: Michael Soto
 * Date: 2026-12-04
 * Version: 0.6.0
 * Intent: End-to-end tests of distribution-service: events go in on Kafka, deliveries
 *         come out in the database, the API and the dead-letter topic.
 * Decision: These run the whole app against real Kafka and PostgreSQL containers and put
 *           events on the topic exactly as asset-api does, keyed by clip id. Each test uses
 *           its own clip ids, so tests never read each other's rows. Retry waits are cut to
 *           milliseconds so the failure tests stay fast. Where a test checks that nothing
 *           happened, it first sends a "marker" event on the same key, which Kafka delivers
 *           after the event under test, and waits for the marker; that proves the first
 *           event was handled instead of guessing with a sleep. @AutoConfigureMetrics turns
 *           on Prometheus, which Spring leaves off in tests, so the scrape can be checked.
 */
package com.michaelsoto.distribution

import com.michaelsoto.distribution.delivery.ControllableDestinationClient
import com.michaelsoto.distribution.delivery.DeliveryRepository
import com.michaelsoto.distribution.delivery.DeliveryStatus
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.common.serialization.StringDeserializer
import org.awaitility.kotlin.atMost
import org.awaitility.kotlin.await
import org.awaitility.kotlin.untilAsserted
import org.junit.jupiter.api.Test
import io.micrometer.core.instrument.MeterRegistry
import org.hamcrest.Matchers.containsString
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.support.KafkaHeaders
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.testcontainers.kafka.KafkaContainer
import java.time.Duration
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@SpringBootTest(
    properties = [
        "distribution.retry.initial-interval=50ms",
        "distribution.retry.max-interval=200ms",
    ],
)
@AutoConfigureMockMvc
@AutoConfigureMetrics
@Import(TestcontainersConfiguration::class)
class DistributionFlowTests {

    @Autowired
    private lateinit var kafkaTemplate: KafkaTemplate<Any, Any>

    @Autowired
    private lateinit var kafka: KafkaContainer

    @Autowired
    private lateinit var deliveries: DeliveryRepository

    @Autowired
    private lateinit var destinations: ControllableDestinationClient

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var metrics: MeterRegistry

    /** Checks that a published clip is sent once to every destination. */
    @Test
    fun publishedClipIsSentToEveryDestination() {
        val clipId = UUID.randomUUID()

        send(clipId, event(clipId, "published"))

        await atMost WAIT untilAsserted {
            val rows = deliveries.findByClipId(clipId)
            assertEquals(listOf("web", "mobile-app", "social"), rows.map { it.destination })
            assertTrue(rows.all { it.status == DeliveryStatus.SENT && it.attempts == 1 && it.lastError == null })
        }
        assertEquals(3, destinations.sent.count { it.first == clipId })
    }

    /** Checks that a status other than published is handled but sent nowhere. */
    @Test
    fun otherStatusesAreNotDistributed() {
        val clipId = UUID.randomUUID()
        val eventId = UUID.randomUUID()

        send(clipId, event(clipId, "ready", eventId))
        waitForMarker(clipId)

        assertTrue(deliveries.isProcessed(eventId))
        assertTrue(deliveries.findByClipId(clipId).isEmpty())
    }

    /** Checks that the same event delivered twice is only acted on once. */
    @Test
    fun duplicateEventIsSkipped() {
        val clipId = UUID.randomUUID()
        val payload = event(clipId, "published")

        send(clipId, payload)
        send(clipId, payload)
        waitForMarker(clipId)

        val rows = deliveries.findByClipId(clipId)
        assertEquals(3, rows.size)
        assertTrue(rows.all { it.attempts == 1 })
        assertEquals(3, destinations.sent.count { it.first == clipId })
    }

    /** Checks that a destination that fails briefly is retried until it works, without resending the others. */
    @Test
    fun shortOutageIsRetriedUntilItWorks() {
        val clipId = UUID.randomUUID()
        destinations.failFor(clipId, "mobile-app", times = 2)

        send(clipId, event(clipId, "published"))

        await atMost WAIT untilAsserted {
            val rows = deliveries.findByClipId(clipId).associateBy { it.destination }
            assertEquals(DeliveryStatus.SENT, rows.getValue("mobile-app").status)
            assertEquals(3, rows.getValue("mobile-app").attempts)
            assertEquals(1, rows.getValue("web").attempts)
            assertEquals(1, rows.getValue("social").attempts)
        }
        assertEquals(3, destinations.sent.count { it.first == clipId })
    }

    /** Checks that a destination that never recovers ends in the dead-letter topic while the others still get the clip. */
    @Test
    fun longOutageEndsInTheDeadLetterTopic() {
        val clipId = UUID.randomUUID()
        destinations.failFor(clipId, "social")
        val payload = event(clipId, "published")

        send(clipId, payload)

        val dead = readDeadLetter(clipId.toString())
        assertEquals(payload, dead.value())
        assertTrue(header(dead, KafkaHeaders.DLT_EXCEPTION_CAUSE_FQCN).endsWith("DeliveryFailedException"))
        await atMost WAIT untilAsserted {
            val rows = deliveries.findByClipId(clipId).associateBy { it.destination }
            assertEquals(DeliveryStatus.DEAD_LETTERED, rows.getValue("social").status)
            assertEquals(4, rows.getValue("social").attempts)
            assertTrue("social is down" in rows.getValue("social").lastError!!)
            assertEquals(DeliveryStatus.SENT, rows.getValue("web").status)
            assertEquals(1, rows.getValue("web").attempts)
        }
    }

    /**
     * Checks the runbook's replay: once the destination is back, putting the dead-lettered
     * message back on the topic finishes the delivery without resending the others.
     */
    @Test
    fun deadLetteredEventCanBeReplayedOnceTheDestinationRecovers() {
        val clipId = UUID.randomUUID()
        val eventId = UUID.randomUUID()
        val deadLetteredBefore = metrics.counter("distribution.dead.lettered", "reason", "DeliveryFailedException").count()
        destinations.failFor(clipId, "social")

        send(clipId, event(clipId, "published", eventId))
        val dead = readDeadLetter(clipId.toString())
        await atMost WAIT untilAsserted {
            assertEquals(DeliveryStatus.DEAD_LETTERED, deliveries.findByClipId(clipId).single { it.destination == "social" }.status)
        }
        assertEquals(
            deadLetteredBefore + 1,
            metrics.counter("distribution.dead.lettered", "reason", "DeliveryFailedException").count(),
        )

        destinations.recover(clipId, "social")
        kafkaTemplate.send(TOPIC, dead.key(), dead.value()).get()

        await atMost WAIT untilAsserted {
            val rows = deliveries.findByClipId(clipId).associateBy { it.destination }
            assertEquals(DeliveryStatus.SENT, rows.getValue("social").status)
            assertEquals(5, rows.getValue("social").attempts)
            assertEquals(1, rows.getValue("web").attempts)
            assertTrue(deliveries.isProcessed(eventId))
        }
        assertEquals(3, destinations.sent.count { it.first == clipId })
    }

    /** Checks that a message that is not an event goes straight to the dead-letter topic. */
    @Test
    fun unreadableMessageGoesStraightToTheDeadLetterTopic() {
        val key = UUID.randomUUID().toString()

        kafkaTemplate.send(TOPIC, key, "this is not an event").get()

        val dead = readDeadLetter(key)
        assertEquals("this is not an event", dead.value())
        assertTrue(header(dead, KafkaHeaders.DLT_EXCEPTION_CAUSE_FQCN).endsWith("InvalidEventException"))
    }

    /** Checks that an event from a newer schema is parked instead of guessed at. */
    @Test
    fun unsupportedSchemaVersionGoesToTheDeadLetterTopic() {
        val clipId = UUID.randomUUID()

        send(clipId, event(clipId, "published").replace("\"schemaVersion\":1", "\"schemaVersion\":2"))

        readDeadLetter(clipId.toString())
        assertTrue(deliveries.findByClipId(clipId).isEmpty())
    }

    /** Checks that the deliveries API lists a clip's sends. */
    @Test
    fun deliveriesApiListsAClipsSends() {
        val clipId = UUID.randomUUID()
        send(clipId, event(clipId, "published"))
        await atMost WAIT untilAsserted { assertEquals(3, deliveries.findByClipId(clipId).size) }

        mockMvc.get("/api/v1/deliveries") { param("clipId", clipId.toString()) }.andExpect {
            status { isOk() }
            jsonPath("$.length()") { value(3) }
            jsonPath("$[0].destination") { value("web") }
            jsonPath("$[0].status") { value("SENT") }
            jsonPath("$[0].attempts") { value(1) }
        }
    }

    /** Checks that the API turns away a clip id that is not a UUID. */
    @Test
    fun deliveriesApiRejectsABadClipId() {
        mockMvc.get("/api/v1/deliveries") { param("clipId", "not-a-uuid") }.andExpect {
            status { isBadRequest() }
        }
    }

    /** Checks that readiness is UP and includes the Kafka listener check. */
    @Test
    fun readinessIncludesTheKafkaListeners() {
        mockMvc.get("/actuator/health/readiness").andExpect {
            status { isOk() }
            jsonPath("$.status") { value("UP") }
            jsonPath("$.components.db.status") { value("UP") }
            jsonPath("$.components.kafkaListeners.status") { value("UP") }
            jsonPath("$.components.kafkaListeners.details['clip-events'].running") { value(true) }
        }
    }

    /** Checks that Prometheus can scrape delivery counts, tagged with the application's name. */
    @Test
    fun prometheusEndpointPublishesDeliveryMetrics() {
        val clipId = UUID.randomUUID()
        send(clipId, event(clipId, "published"))
        await atMost WAIT untilAsserted { assertEquals(3, deliveries.findByClipId(clipId).size) }

        mockMvc.get("/actuator/prometheus").andExpect {
            status { isOk() }
            content { string(containsString("distribution_deliveries_total{application=\"distribution-service\"")) }
            content { string(containsString("distribution_send_seconds_count")) }
            content { string(containsString("distribution_events_processed_total")) }
        }
    }

    /** Builds an event in the same JSON shape asset-api sends. */
    private fun event(clipId: UUID, toStatus: String, eventId: UUID = UUID.randomUUID()) =
        """{"eventId":"$eventId","eventType":"clip.status-changed","schemaVersion":1,"clipId":"$clipId",""" +
            """"fromStatus":"ready","toStatus":"$toStatus","reason":null,"title":"Test clip",""" +
            """"sport":"soccer","occurredAt":"2026-12-04T18:30:00Z"}"""

    /** Puts one event on the topic, keyed by clip id like asset-api, and waits for Kafka to take it. */
    private fun send(clipId: UUID, payload: String) {
        kafkaTemplate.send(TOPIC, clipId.toString(), payload).get()
    }

    /** Sends a marker event on the same key and waits until it is handled, so everything before it is too. */
    private fun waitForMarker(key: UUID) {
        val markerId = UUID.randomUUID()
        send(key, event(UUID.randomUUID(), "processing", markerId))
        await atMost WAIT untilAsserted { assertTrue(deliveries.isProcessed(markerId)) }
    }

    /** Reads the dead-letter topic until a message with this key shows up. */
    private fun readDeadLetter(key: String): ConsumerRecord<String, String> {
        val props = mapOf(
            ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG to kafka.bootstrapServers,
            ConsumerConfig.GROUP_ID_CONFIG to "test-${UUID.randomUUID()}",
            ConsumerConfig.AUTO_OFFSET_RESET_CONFIG to "earliest",
        )
        KafkaConsumer(props, StringDeserializer(), StringDeserializer()).use { consumer ->
            consumer.subscribe(listOf(DLT))
            val deadline = System.nanoTime() + WAIT.toNanos()
            while (System.nanoTime() < deadline) {
                consumer.poll(Duration.ofMillis(500)).firstOrNull { it.key() == key }?.let { return it }
            }
        }
        throw AssertionError("No dead-letter message with key $key")
    }

    /** Reads one header as text. */
    private fun header(record: ConsumerRecord<String, String>, name: String): String =
        String(record.headers().lastHeader(name).value())

    private companion object {
        const val TOPIC = "clip-status-changed"
        const val DLT = "clip-status-changed.DLT"
        val WAIT: Duration = Duration.ofSeconds(30)
    }
}
