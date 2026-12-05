/*
 * Programmer: Michael Soto
 * Date: 2026-12-04
 * Version: 0.6.0
 * Intent: Shows whether clip events are flowing: an "outbox" entry in /actuator/health and
 *         two gauges, outbox.pending and outbox.oldest.age, for monitoring.
 * Decision: The signal is the age of the oldest unsent event, not the count. A burst of
 *           changes can leave many events pending for a moment, which is normal; one event
 *           waiting longer than asset-api.events.stuck-after means the relay cannot reach
 *           Kafka. Health turns DOWN then, so an alert fires, but only the overall health
 *           changes: readiness leaves the outbox out, because the API still works and
 *           taking it out of service would only make things worse. The health check and
 *           the gauges run the same two queries, so they always agree.
 */
package com.michaelsoto.assetapi.events;

import java.time.Clock;
import java.time.Duration;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

@Component
public class OutboxHealthIndicator implements HealthIndicator, MeterBinder {

    private final OutboxEventRepository outbox;
    private final EventsProperties properties;
    private final Clock clock;

    /**
     * Creates the indicator.
     *
     * @param outbox     outbox storage
     * @param properties event settings, for the stuck-after limit
     * @param clock      the time source, so tests can fix it
     */
    public OutboxHealthIndicator(OutboxEventRepository outbox, EventsProperties properties, Clock clock) {
        this.outbox = outbox;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * Reports UP while events are flowing and DOWN once the oldest unsent one is too old.
     *
     * @return the outbox's health, with the pending count and the oldest event's age
     */
    @Override
    public Health health() {
        long pending = outbox.countBySentAtIsNull();
        Duration oldest = oldestPendingAge();
        Health.Builder builder = oldest.compareTo(properties.stuckAfter()) > 0 ? Health.down() : Health.up();
        return builder
                .withDetail("pending", pending)
                .withDetail("oldestPendingSeconds", oldest.toSeconds())
                .withDetail("stuckAfterSeconds", properties.stuckAfter().toSeconds())
                .build();
    }

    /**
     * Registers the outbox gauges; Micrometer reads them on each scrape.
     *
     * @param registry the application's meter registry
     */
    @Override
    public void bindTo(MeterRegistry registry) {
        Gauge.builder("outbox.pending", outbox, OutboxEventRepository::countBySentAtIsNull)
                .description("Clip events recorded but not yet sent to Kafka")
                .register(registry);
        Gauge.builder("outbox.oldest.age", this, indicator -> indicator.oldestPendingAge().toMillis() / 1000.0)
                .description("Age of the oldest clip event not yet sent to Kafka")
                .baseUnit("seconds")
                .register(registry);
    }

    /**
     * Works out how long the oldest unsent event has been waiting.
     *
     * @return its age, or zero when nothing is waiting
     */
    Duration oldestPendingAge() {
        return outbox.findFirstBySentAtIsNullOrderByIdAsc()
                .map(event -> Duration.between(event.getCreatedAt(), clock.instant()))
                .filter(age -> !age.isNegative())
                .orElse(Duration.ZERO);
    }
}
