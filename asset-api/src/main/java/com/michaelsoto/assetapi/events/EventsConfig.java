/*
 * Programmer: Michael Soto
 * Date: 2026-12-04
 * Version: 0.6.0
 * Intent: Wires up clip events: the settings, the Kafka topic and the outbox relay.
 * Decision: The topic is declared as a bean, so Spring creates it on startup with the
 *           partition count we chose instead of relying on Kafka's auto-create defaults.
 *           Messages are keyed by clip id, so every event for one clip lands on the same
 *           partition and is read in order. The relay can be switched off with
 *           asset-api.events.relay-enabled=false, for example to inspect pending rows.
 *           One shared Clock bean supplies the time to the relay and the outbox health
 *           check, so tests can replace it with a fixed clock.
 */
package com.michaelsoto.assetapi.events;

import java.time.Clock;

import io.micrometer.core.instrument.MeterRegistry;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration
@EnableScheduling
@EnableConfigurationProperties(EventsProperties.class)
public class EventsConfig {

    /**
     * Supplies the current time in UTC.
     *
     * @return the system clock
     */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    /**
     * Declares the status-event topic.
     *
     * @param properties topic name and partition count
     * @return the topic definition
     */
    @Bean
    public NewTopic clipStatusChangedTopic(EventsProperties properties) {
        return TopicBuilder.name(properties.topic())
                .partitions(properties.partitions())
                .replicas(1)
                .build();
    }

    /**
     * Creates the background relay unless it has been switched off.
     *
     * @param outbox       outbox storage
     * @param kafka        the Kafka producer
     * @param transactions transaction helper
     * @param properties   event settings
     * @param metrics      where the relay counts sends and failures
     * @param clock        the time source for sent_at
     * @return the relay
     */
    @Bean
    @ConditionalOnProperty(name = "asset-api.events.relay-enabled", havingValue = "true", matchIfMissing = true)
    public OutboxRelay outboxRelay(OutboxEventRepository outbox, KafkaTemplate<String, String> kafka,
            TransactionTemplate transactions, EventsProperties properties, MeterRegistry metrics, Clock clock) {
        return new OutboxRelay(outbox, kafka, transactions, properties, metrics, clock);
    }
}
