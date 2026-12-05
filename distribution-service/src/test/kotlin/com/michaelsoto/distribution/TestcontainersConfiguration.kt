/*
 * Programmer: Michael Soto
 * Date: 2026-12-04
 * Version: 0.5.0
 * Intent: Starts a real Kafka broker and a real PostgreSQL database in Docker for the tests.
 * Decision: Same images as docker-compose.yml, so tests run against the real thing.
 *           @ServiceConnection points Spring at both with no extra settings. The real
 *           destination client is replaced with ControllableDestinationClient, so a test
 *           can make one destination fail and watch the retries happen. Every test class
 *           imports this one configuration, so the containers start once per run.
 */
package com.michaelsoto.distribution

import com.michaelsoto.distribution.delivery.ControllableDestinationClient
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import org.testcontainers.kafka.KafkaContainer
import org.testcontainers.postgresql.PostgreSQLContainer

@TestConfiguration(proxyBeanMethods = false)
class TestcontainersConfiguration {

    /** Starts one Kafka broker for the test run. */
    @Bean
    @ServiceConnection
    fun kafkaContainer(): KafkaContainer = KafkaContainer(KAFKA_IMAGE)

    /** Starts one PostgreSQL database for the test run. */
    @Bean
    @ServiceConnection
    fun postgresContainer(): PostgreSQLContainer = PostgreSQLContainer(POSTGRES_IMAGE)

    /** A destination client the tests can tell to fail. */
    @Bean
    @Primary
    fun controllableDestinationClient(): ControllableDestinationClient = ControllableDestinationClient()

    companion object {
        /** Kept the same as docker-compose.yml. */
        const val KAFKA_IMAGE = "apache/kafka:4.4.0"

        /** Kept the same as docker-compose.yml. */
        const val POSTGRES_IMAGE = "postgres:17"
    }
}
