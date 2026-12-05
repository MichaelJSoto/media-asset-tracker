/*
 * Programmer: Michael Soto
 * Date: 2026-12-04
 * Version: 0.6.0
 * Intent: Reports whether the Kafka consumers are running, as "kafkaListeners" in
 *         /actuator/health and in the readiness probe.
 * Decision: The database check alone would stay UP while the service silently stopped
 *           reading events, which is the failure that matters most here. A listener that
 *           has stopped (for example after a fatal consumer error) turns readiness DOWN.
 *           A broker outage does not: the consumers keep running and reconnect on their
 *           own, and the runbook watches consumer lag for that case instead. The details
 *           list each listener and how many partitions it holds, which shows at a glance
 *           whether this copy of the service has been given any work.
 */
package com.michaelsoto.distribution.event

import org.springframework.boot.health.contributor.Health
import org.springframework.boot.health.contributor.HealthIndicator
import org.springframework.kafka.config.KafkaListenerEndpointRegistry
import org.springframework.stereotype.Component

@Component
class KafkaListenersHealthIndicator(
    private val registry: KafkaListenerEndpointRegistry,
) : HealthIndicator {

    /**
     * Reports UP when every listener container is running, DOWN otherwise.
     *
     * @return the listeners' health, with each one's state and partition count
     */
    override fun health(): Health {
        val containers = registry.listenerContainers
        val details = containers.associate { container ->
            container.listenerId.orEmpty() to mapOf(
                "running" to container.isRunning,
                "partitions" to (container.assignedPartitions?.size ?: 0),
            )
        }
        val allRunning = containers.isNotEmpty() && containers.all { it.isRunning }
        val builder = if (allRunning) Health.up() else Health.down()
        return builder.withDetails(details).build()
    }
}
