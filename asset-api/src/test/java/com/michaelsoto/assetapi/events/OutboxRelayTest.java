/*
 * Programmer: Michael Soto
 * Date: 2026-12-04
 * Version: 0.6.0
 * Intent: Unit tests of how the outbox relay handles Kafka answering yes or no.
 * Decision: Kafka and the database are replaced with Mockito mocks, so these tests can
 *           make a send fail on demand and run in milliseconds. The end-to-end tests in
 *           ClipEventsTests cover the happy path against real systems. A simple in-memory
 *           meter registry checks that sends and failures are counted.
 */
package com.michaelsoto.assetapi.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.support.TransactionTemplate;

class OutboxRelayTest {

    private static final Instant NOW = Instant.parse("2026-12-03T15:00:00Z");

    private KafkaTemplate<String, String> kafka;
    private MeterRegistry metrics;
    private OutboxRelay relay;

    /** Builds a relay with a mocked Kafka producer and a fixed clock before each test. */
    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        kafka = mock(KafkaTemplate.class);
        metrics = new SimpleMeterRegistry();
        EventsProperties properties = new EventsProperties("clip-status-changed", 3, true,
                Duration.ofMillis(500), 100, Duration.ofSeconds(1), Duration.ofMinutes(2));
        relay = new OutboxRelay(mock(OutboxEventRepository.class), kafka, mock(TransactionTemplate.class),
                properties, metrics, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    /** Checks that acknowledged events are stamped as sent with the clock's time. */
    @Test
    void sentEventsAreMarkedSent() {
        OutboxEvent first = event("clip-a", "{\"n\":1}");
        OutboxEvent second = event("clip-a", "{\"n\":2}");
        when(kafka.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));

        int sent = relay.sendClaimed(List.of(first, second));

        assertThat(sent).isEqualTo(2);
        assertThat(first.getSentAt()).isEqualTo(NOW);
        assertThat(second.getSentAt()).isEqualTo(NOW);
        assertThat(first.getAttempts()).isEqualTo(1);
        assertThat(metrics.counter("outbox.sent").count()).isEqualTo(2);
        assertThat(metrics.counter("outbox.send.failures").count()).isZero();
    }

    /** Checks that a failed send is recorded and stops the batch, so later events cannot overtake it. */
    @Test
    void failedSendStopsTheBatchAndKeepsTheEventUnsent() {
        OutboxEvent first = event("clip-b", "{\"n\":1}");
        OutboxEvent second = event("clip-b", "{\"n\":2}");
        when(kafka.send("clip-status-changed", "clip-b", "{\"n\":1}"))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker down")));

        int sent = relay.sendClaimed(List.of(first, second));

        assertThat(sent).isZero();
        assertThat(first.getSentAt()).isNull();
        assertThat(first.getAttempts()).isEqualTo(1);
        assertThat(first.getLastError()).contains("broker down");
        assertThat(second.getAttempts()).isZero();
        verify(kafka, never()).send("clip-status-changed", "clip-b", "{\"n\":2}");
        assertThat(metrics.counter("outbox.send.failures").count()).isEqualTo(1);
        assertThat(metrics.counter("outbox.sent").count()).isZero();
    }

    /** Checks that a very long error is cut to fit the database column. */
    @Test
    void longErrorsAreCutToTheColumnSize() {
        OutboxEvent event = event("clip-c", "{}");

        event.recordFailure("x".repeat(OutboxEvent.MAX_ERROR_LENGTH + 50));

        assertThat(event.getLastError()).hasSize(OutboxEvent.MAX_ERROR_LENGTH);
    }

    /**
     * Makes an unsent outbox event.
     *
     * @param key     the message key
     * @param payload the JSON payload
     * @return the event
     */
    private static OutboxEvent event(String key, String payload) {
        return new OutboxEvent(UUID.randomUUID(), UUID.randomUUID(), "clip-status-changed", key, payload, NOW);
    }
}
