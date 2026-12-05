/*
 * Programmer: Michael Soto
 * Date: 2026-12-04
 * Version: 0.6.0
 * Intent: Unit tests of when the outbox health check reports UP or DOWN.
 * Decision: The repository is a Mockito mock and the clock is fixed, so each test can set
 *           the oldest unsent event's age exactly, including right at the limit, without
 *           waiting minutes for a real event to age.
 */
package com.michaelsoto.assetapi.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;

class OutboxHealthIndicatorTest {

    private static final Instant NOW = Instant.parse("2026-12-04T15:00:00Z");
    private static final Duration STUCK_AFTER = Duration.ofMinutes(2);

    private OutboxEventRepository outbox;
    private OutboxHealthIndicator indicator;

    /** Builds the indicator with a mocked repository and a fixed clock before each test. */
    @BeforeEach
    void setUp() {
        outbox = mock(OutboxEventRepository.class);
        EventsProperties properties = new EventsProperties("clip-status-changed", 3, true,
                Duration.ofMillis(500), 100, Duration.ofSeconds(1), STUCK_AFTER);
        indicator = new OutboxHealthIndicator(outbox, properties, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    /** Checks that an empty outbox is UP with nothing pending. */
    @Test
    void emptyOutboxIsUp() {
        when(outbox.countBySentAtIsNull()).thenReturn(0L);
        when(outbox.findFirstBySentAtIsNullOrderByIdAsc()).thenReturn(Optional.empty());

        Health health = indicator.health();

        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).containsEntry("pending", 0L).containsEntry("oldestPendingSeconds", 0L);
    }

    /** Checks that events younger than the limit, even many of them, still count as UP. */
    @Test
    void recentPendingEventsAreUp() {
        when(outbox.countBySentAtIsNull()).thenReturn(40L);
        when(outbox.findFirstBySentAtIsNullOrderByIdAsc()).thenReturn(Optional.of(recordedAgo(STUCK_AFTER)));

        Health health = indicator.health();

        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).containsEntry("pending", 40L).containsEntry("oldestPendingSeconds", 120L);
    }

    /** Checks that one event older than the limit turns the outbox DOWN. */
    @Test
    void stuckEventIsDown() {
        when(outbox.countBySentAtIsNull()).thenReturn(1L);
        when(outbox.findFirstBySentAtIsNullOrderByIdAsc())
                .thenReturn(Optional.of(recordedAgo(STUCK_AFTER.plusSeconds(1))));

        Health health = indicator.health();

        assertThat(health.getStatus()).isEqualTo(Status.DOWN);
        assertThat(health.getDetails()).containsEntry("pending", 1L).containsEntry("oldestPendingSeconds", 121L);
    }

    /** Checks that the gauges read the same numbers the health check reports. */
    @Test
    void gaugesReportPendingCountAndOldestAge() {
        when(outbox.countBySentAtIsNull()).thenReturn(3L);
        when(outbox.findFirstBySentAtIsNullOrderByIdAsc()).thenReturn(Optional.of(recordedAgo(Duration.ofSeconds(90))));
        MeterRegistry registry = new SimpleMeterRegistry();

        indicator.bindTo(registry);

        assertThat(registry.get("outbox.pending").gauge().value()).isEqualTo(3.0);
        assertThat(registry.get("outbox.oldest.age").gauge().value()).isEqualTo(90.0);
    }

    /**
     * Makes an unsent event recorded some time before the fixed clock's now.
     *
     * @param age how long ago it was recorded
     * @return the event
     */
    private static OutboxEvent recordedAgo(Duration age) {
        return new OutboxEvent(UUID.randomUUID(), UUID.randomUUID(), "clip-status-changed", "key", "{}",
                NOW.minus(age));
    }
}
