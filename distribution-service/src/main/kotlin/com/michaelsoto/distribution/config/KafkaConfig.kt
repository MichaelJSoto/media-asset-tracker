/*
 * Programmer: Michael Soto
 * Date: 2026-12-04
 * Version: 0.6.0
 * Intent: Sets up the topics, retries and dead-letter topic for reading clip events.
 * Decision: A failed event is retried a few times with a growing wait (exponential
 *           backoff), because most send failures are short outages. After the last
 *           retry, or right away for a message that can never be read, it is copied to
 *           clip-status-changed.DLT on the same partition with the error in its headers,
 *           and the consumer moves on, so one bad event never blocks the clips behind it.
 *           The dead-letter topic keeps it for a person to inspect and replay. Both topics
 *           are declared here too, so the service starts cleanly even before asset-api
 *           has created the source topic; Kafka leaves an existing topic as it is.
 *           Every dead-lettered message is counted (distribution.dead.lettered), tagged
 *           with the kind of error, because a growing count is the main alert for this
 *           service. The counters for the two expected errors start at zero on startup:
 *           Prometheus cannot see an increase in a counter whose first value is already 1,
 *           so without this the very first dead letter would never raise the alert.
 */
package com.michaelsoto.distribution.config

import com.michaelsoto.distribution.delivery.DeliveryFailedException
import com.michaelsoto.distribution.delivery.DeliveryRepository
import com.michaelsoto.distribution.event.EventParser
import com.michaelsoto.distribution.event.InvalidEventException
import io.micrometer.core.instrument.MeterRegistry
import org.apache.kafka.clients.admin.NewTopic
import org.apache.kafka.common.TopicPartition
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.TopicBuilder
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.listener.ConsumerRecordRecoverer
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer
import org.springframework.kafka.listener.DefaultErrorHandler
import org.springframework.util.backoff.ExponentialBackOff
import java.time.Clock
import java.time.Instant

@Configuration
class KafkaConfig {

    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * Declares the source topic with the same partition count asset-api uses.
     *
     * @param properties topic settings
     * @return the topic definition
     */
    @Bean
    fun clipStatusChangedTopic(properties: DistributionProperties): NewTopic =
        TopicBuilder.name(properties.topic).partitions(properties.partitions).replicas(1).build()

    /**
     * Declares the dead-letter topic, with one partition per source partition.
     *
     * @param properties topic settings
     * @return the topic definition
     */
    @Bean
    fun deadLetterTopic(properties: DistributionProperties): NewTopic =
        TopicBuilder.name(properties.deadLetterTopic).partitions(properties.partitions).replicas(1).build()

    /**
     * Where a failed event ends up: the dead-letter topic, then its deliveries marked
     * DEAD_LETTERED so the API shows why the clip never reached a destination.
     *
     * @param template the Kafka producer
     * @param properties the dead-letter topic name
     * @param parser reads the event id back from the failed message, when it can
     * @param deliveries delivery storage
     * @param clock time source
     * @param metrics where dead-lettered messages are counted
     * @return the recoverer
     */
    @Bean
    fun deadLetterRecoverer(
        template: KafkaTemplate<Any, Any>,
        properties: DistributionProperties,
        parser: EventParser,
        deliveries: DeliveryRepository,
        clock: Clock,
        metrics: MeterRegistry,
    ): ConsumerRecordRecoverer {
        listOf(DeliveryFailedException::class.java, InvalidEventException::class.java).forEach {
            metrics.counter("distribution.dead.lettered", "reason", it.simpleName)
        }
        val publisher = DeadLetterPublishingRecoverer(template) { record, _ ->
            TopicPartition(properties.deadLetterTopic, record.partition())
        }
        return ConsumerRecordRecoverer { record, ex ->
            publisher.accept(record, ex)
            val reason = (ex.cause ?: ex).javaClass.simpleName
            metrics.counter("distribution.dead.lettered", "reason", reason).increment()
            val eventId = runCatching { parser.parse(record.value() as String?).eventId }.getOrNull()
            if (eventId != null) {
                deliveries.markDeadLettered(eventId, Instant.now(clock))
            }
            log.error(
                "Moved message at {}-{}@{} to {}: {}",
                record.topic(), record.partition(), record.offset(), properties.deadLetterTopic, ex.cause?.message ?: ex.message,
            )
        }
    }

    /**
     * Retries failed events with exponential backoff, then hands them to the recoverer.
     * Messages that can never be read skip the retries.
     *
     * @param recoverer what to do after the last retry
     * @param properties retry timing
     * @return the error handler Spring Boot attaches to every listener
     */
    @Bean
    fun errorHandler(recoverer: ConsumerRecordRecoverer, properties: DistributionProperties): DefaultErrorHandler {
        val retry = properties.retry
        val backOff = ExponentialBackOff(retry.initialInterval.toMillis(), retry.multiplier).apply {
            maxInterval = retry.maxInterval.toMillis()
            maxAttempts = retry.maxRetries.toLong()
        }
        return DefaultErrorHandler(recoverer, backOff).apply {
            addNotRetryableExceptions(InvalidEventException::class.java)
        }
    }

    /** The system clock, as a bean so tests could swap it. */
    @Bean
    fun clock(): Clock = Clock.systemUTC()
}
