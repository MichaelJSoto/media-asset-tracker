/*
 * Programmer: Michael Soto
 * Date: 2026-12-04
 * Version: 0.6.0
 * Intent: Sends recorded clip events from the outbox to Kafka in the background.
 * Decision: Every relay interval, it claims a batch of unsent rows, sends each one and
 *           waits for Kafka to acknowledge it before stamping sent_at. If a send fails,
 *           it records the error and stops the batch, so later events for the same clip
 *           never overtake an earlier one; the next run tries again. This gives
 *           at-least-once delivery: if the app dies after Kafka acknowledges but before
 *           the commit, the event is sent again, and consumers drop it by eventId. If
 *           Kafka is down, the API keeps working and events wait in the table.
 *           It counts sends (outbox.sent) and failures (outbox.send.failures), and puts
 *           the clip and event ids in the logging context while it reports a failure, so
 *           a JSON log line can be searched by clip.
 */
package com.michaelsoto.assetapi.events;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;

public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxEventRepository outbox;
    private final KafkaTemplate<String, String> kafka;
    private final TransactionTemplate transactions;
    private final EventsProperties properties;
    private final Clock clock;
    private final Counter sentCounter;
    private final Counter failureCounter;

    /**
     * Creates the relay.
     *
     * @param outbox       outbox storage
     * @param kafka        the Kafka producer
     * @param transactions runs each batch in its own database transaction
     * @param properties   batch size and send timeout
     * @param metrics      where sends and failures are counted
     * @param clock        the time source for sent_at, so tests can fix it
     */
    public OutboxRelay(OutboxEventRepository outbox, KafkaTemplate<String, String> kafka,
            TransactionTemplate transactions, EventsProperties properties, MeterRegistry metrics, Clock clock) {
        this.outbox = outbox;
        this.kafka = kafka;
        this.transactions = transactions;
        this.properties = properties;
        this.clock = clock;
        this.sentCounter = Counter.builder("outbox.sent")
                .description("Clip events Kafka acknowledged")
                .register(metrics);
        this.failureCounter = Counter.builder("outbox.send.failures")
                .description("Clip event sends that failed and will be retried")
                .register(metrics);
    }

    /** Runs one relay pass on a fixed delay; errors are logged so the schedule keeps going. */
    @Scheduled(fixedDelayString = "${asset-api.events.relay-interval}")
    public void relayOnSchedule() {
        try {
            relayBatch();
        } catch (RuntimeException ex) {
            log.warn("Outbox relay run failed; will retry next run", ex);
        }
    }

    /**
     * Claims and sends one batch of unsent events in a single transaction.
     *
     * @return how many events were sent
     */
    public int relayBatch() {
        Integer sent = transactions.execute(status -> sendClaimed(outbox.claimUnsent(properties.batchSize())));
        return sent == null ? 0 : sent;
    }

    /**
     * Sends claimed events in order, stopping at the first failure.
     *
     * @param batch events claimed by this transaction, oldest first
     * @return how many were sent
     */
    int sendClaimed(List<OutboxEvent> batch) {
        int sent = 0;
        for (OutboxEvent event : batch) {
            try {
                kafka.send(event.getTopic(), event.getEventKey(), event.getPayload())
                        .get(properties.sendTimeout().toMillis(), TimeUnit.MILLISECONDS);
                event.markSent(Instant.now(clock));
                sentCounter.increment();
                sent++;
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                event.recordFailure("interrupted while sending");
                failureCounter.increment();
                break;
            } catch (Exception ex) {
                event.recordFailure(ex.getClass().getSimpleName() + ": " + ex.getMessage());
                failureCounter.increment();
                try (MDC.MDCCloseable clip = MDC.putCloseable("clipId", String.valueOf(event.getClipId()));
                        MDC.MDCCloseable id = MDC.putCloseable("eventId", String.valueOf(event.getEventId()))) {
                    log.warn("Could not send event {} for clip {} (attempt {}); will retry",
                            event.getEventId(), event.getClipId(), event.getAttempts());
                }
                break;
            }
        }
        if (sent > 0) {
            log.debug("Sent {} clip events to Kafka", sent);
        }
        return sent;
    }
}
