/*
 * Programmer: Michael Soto
 * Date: 2026-12-04
 * Version: 0.5.0
 * Intent: Typed settings for distribution-service under the "distribution" prefix.
 * Decision: One data class with defaults in application.yml, so topics, destinations and
 *           retry timing are all named in one place and can be changed per environment
 *           without touching code.
 */
package com.michaelsoto.distribution.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * Settings for the service.
 *
 * @property topic the status-event topic asset-api publishes to
 * @property consumerGroup the Kafka consumer group every copy of this service joins
 * @property deadLetterTopic where events go after every retry fails or when they cannot be read
 * @property partitions partition count for the dead-letter topic; matches the source topic
 * @property destinations where a published clip is sent, for example web and mobile
 * @property retry how failed sends are retried before an event is dead-lettered
 * @property simulatedFailures destinations the built-in simulator should fail, for demos
 */
@ConfigurationProperties("distribution")
data class DistributionProperties(
    val topic: String,
    val consumerGroup: String,
    val deadLetterTopic: String,
    val partitions: Int,
    val destinations: List<String>,
    val retry: Retry,
    val simulatedFailures: Set<String> = emptySet(),
) {
    /**
     * Retry timing.
     *
     * @property maxRetries retries after the first try, so total tries is this plus one
     * @property initialInterval wait before the first retry
     * @property multiplier how much each wait grows
     * @property maxInterval the longest single wait
     */
    data class Retry(
        val maxRetries: Int,
        val initialInterval: Duration,
        val multiplier: Double,
        val maxInterval: Duration,
    )
}
