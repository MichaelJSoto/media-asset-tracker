/*
 * Programmer: Michael Soto
 * Date: 2026-12-04
 * Version: 0.6.0
 * Intent: End-to-end tests that every clip status change puts the right event on Kafka.
 * Decision: These tests run the real API, database, outbox relay and a real Kafka broker,
 *           then read the topic back with a plain Kafka consumer. They are not wrapped in
 *           a rolled-back transaction, because the relay only sees committed rows. Each
 *           test makes its own clip and reads only that clip's key, so tests never see
 *           each other's events. The metrics test compares counts before and after,
 *           because the meter registry is shared by every test in this context.
 */
package com.michaelsoto.assetapi.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import com.michaelsoto.assetapi.TestcontainersConfiguration;
import com.michaelsoto.assetapi.clip.Clip;
import com.michaelsoto.assetapi.clip.ClipStatus;

import io.micrometer.core.instrument.MeterRegistry;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.IllegalTransactionStateException;
import org.testcontainers.kafka.KafkaContainer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ClipEventsTests {

    private static final String TOPIC = "clip-status-changed";
    private static final Duration WAIT = Duration.ofSeconds(30);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private KafkaContainer kafka;

    @Autowired
    private OutboxEventRepository outbox;

    @Autowired
    private ClipEventRecorder recorder;

    @Autowired
    private JsonMapper json;

    @Autowired
    private MeterRegistry metrics;

    /** Checks that creating a clip and moving it sends two events, in order, keyed by the clip id. */
    @Test
    void createAndTransitionSendEventsInOrder() throws Exception {
        String id = createClip("Buzzer beater", "events-order");
        transition(id, "{\"to\": \"processing\"}", 200);

        List<ConsumerRecord<String, String>> records = readEventsFor(id, 2);

        assertThat(records).extracting(ConsumerRecord::key).containsExactly(id, id);
        JsonNode first = json.readTree(records.get(0).value());
        JsonNode second = json.readTree(records.get(1).value());

        assertThat(first.path("eventType").asString()).isEqualTo(ClipStatusChangedEvent.TYPE);
        assertThat(first.path("schemaVersion").asInt()).isEqualTo(ClipStatusChangedEvent.SCHEMA_VERSION);
        assertThat(first.path("clipId").asString()).isEqualTo(id);
        assertThat(first.path("fromStatus").isNull()).isTrue();
        assertThat(first.path("toStatus").asString()).isEqualTo("received");
        assertThat(first.path("title").asString()).isEqualTo("Buzzer beater");
        assertThat(first.path("sport").asString()).isEqualTo("events-order");

        assertThat(second.path("fromStatus").asString()).isEqualTo("received");
        assertThat(second.path("toStatus").asString()).isEqualTo("processing");
        assertThat(second.path("eventId").asString()).isNotEqualTo(first.path("eventId").asString());
        assertThat(Instant.parse(second.path("occurredAt").asString()))
                .isAfterOrEqualTo(Instant.parse(first.path("occurredAt").asString()));
    }

    /** Checks that a move to failed carries its reason in the event. */
    @Test
    void failedTransitionCarriesReason() throws Exception {
        String id = createClip("Rain delay feed", "events-failed");
        transition(id, "{\"to\": \"failed\", \"reason\": \"Source file was corrupt\"}", 200);

        List<ConsumerRecord<String, String>> records = readEventsFor(id, 2);

        JsonNode moved = json.readTree(records.get(1).value());
        assertThat(moved.path("toStatus").asString()).isEqualTo("failed");
        assertThat(moved.path("reason").asString()).isEqualTo("Source file was corrupt");
    }

    /** Checks that a move the rules forbid records no event, because its transaction rolls back. */
    @Test
    void rejectedTransitionRecordsNoEvent() throws Exception {
        String id = createClip("Bench clear", "events-rejected");
        transition(id, "{\"to\": \"published\"}", 409);

        List<OutboxEvent> recorded = outbox.findByClipIdOrderByIdAsc(UUID.fromString(id));
        assertThat(recorded).hasSize(1);
        assertThat(recorded.get(0).getPayload()).contains("\"toStatus\":\"received\"");
    }

    /** Checks that the relay stamps each event as sent after Kafka acknowledges it. */
    @Test
    void relayMarksEventsSent() throws Exception {
        String id = createClip("Hat trick", "events-relay");
        UUID clipId = UUID.fromString(id);

        await().atMost(WAIT).untilAsserted(() -> assertThat(outbox.findByClipIdOrderByIdAsc(clipId))
                .singleElement()
                .satisfies(event -> {
                    assertThat(event.getSentAt()).isNotNull();
                    assertThat(event.getAttempts()).isEqualTo(1);
                    assertThat(event.getLastError()).isNull();
                    assertThat(event.getEventKey()).isEqualTo(id);
                }));
    }

    /** Checks that status changes are counted by new status, and a rejected move is not counted. */
    @Test
    void statusChangesAreCounted() throws Exception {
        double publishedBefore = statusChanges("PUBLISHED");
        double failedBefore = statusChanges("FAILED");
        String id = createClip("Overtime winner", "events-metrics");

        transition(id, "{\"to\": \"published\"}", 409);
        transition(id, "{\"to\": \"failed\", \"reason\": \"Audio out of sync\"}", 200);

        assertThat(statusChanges("PUBLISHED")).isEqualTo(publishedBefore);
        assertThat(statusChanges("FAILED")).isEqualTo(failedBefore + 1);
    }

    /** Checks that the recorder refuses to run outside a transaction, so an event can never be saved alone. */
    @Test
    void recorderRequiresATransaction() {
        Clip clip = new Clip("Lone event", "events-mandatory", null, 10, "camera-1");

        assertThatThrownBy(() -> recorder.statusChanged(
                clip, null, ClipStatus.RECEIVED, null, Instant.now()))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    /**
     * Reads how many status changes to one status have been counted so far.
     *
     * @param status the new status, as the counter tags it
     * @return the count
     */
    private double statusChanges(String status) {
        return metrics.counter("clip.status.changes", "status", status).count();
    }

    /**
     * Creates a clip through the API.
     *
     * @param title the clip's title
     * @param sport a sport name unique to the test
     * @return the new clip's id
     */
    private String createClip(String title, String sport) throws Exception {
        String body = """
                {"title": "%s", "sport": "%s", "durationSeconds": 42, "source": "camera-3"}
                """.formatted(title, sport);
        String response = mockMvc.perform(post("/api/v1/clips")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.id");
    }

    /**
     * Moves a clip through the API and checks the HTTP status.
     *
     * @param id       the clip's id
     * @param body     the transition request JSON
     * @param expected the HTTP status the API should answer with
     */
    private void transition(String id, String body, int expected) throws Exception {
        mockMvc.perform(post("/api/v1/clips/{id}/transitions", id)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(expected));
    }

    /**
     * Reads the topic from the start until it has seen the expected number of events for one clip.
     *
     * @param clipId the clip's id, which is the message key
     * @param count  how many events to wait for
     * @return that clip's events, in the order Kafka delivered them
     */
    private List<ConsumerRecord<String, String>> readEventsFor(String clipId, int count) {
        Map<String, Object> config = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        List<ConsumerRecord<String, String>> found = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(config)) {
            consumer.subscribe(List.of(TOPIC));
            await().atMost(WAIT).until(() -> {
                consumer.poll(Duration.ofMillis(500)).forEach(record -> {
                    if (clipId.equals(record.key())) {
                        found.add(record);
                    }
                });
                return found.size() >= count;
            });
        }
        assertThat(found).hasSize(count);
        return found;
    }
}
