/*
 * Programmer: Michael Soto
 * Date: 2026-12-03
 * Version: 0.4.0
 * Intent: Starts a real Kafka broker in Docker for the tests that load the whole app.
 * Decision: Testcontainers runs the same Kafka image as Docker Compose, so tests talk to
 *           a real broker instead of a fake. @ServiceConnection points Spring at it with
 *           no extra settings. Every test class imports this one configuration, so Spring
 *           builds one shared context and the broker starts once per test run. PostgreSQL
 *           still comes from Compose locally and a service container in CI.
 */
package com.michaelsoto.assetapi;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.kafka.KafkaContainer;

@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    /** The Kafka image, kept the same as docker-compose.yml. */
    public static final String KAFKA_IMAGE = "apache/kafka:4.4.0";

    /**
     * Starts one Kafka broker for the test run.
     *
     * @return the running container, which tests can also use to read the topic
     */
    @Bean
    @ServiceConnection
    public KafkaContainer kafkaContainer() {
        return new KafkaContainer(KAFKA_IMAGE);
    }
}
