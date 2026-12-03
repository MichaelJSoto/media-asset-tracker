/*
 * Programmer: Michael Soto
 * Date: 2026-12-03
 * Version: 0.4.0
 * Intent: Settings for clip events: the topic and how the outbox relay runs.
 * Decision: Kept in one typed record under asset-api.events, so every setting has a
 *           name, a type and a default in application.yml instead of scattered strings.
 */
package com.michaelsoto.assetapi.events;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Event settings.
 *
 * @param topic         Kafka topic for status events
 * @param partitions    partitions to create the topic with
 * @param relayEnabled  whether the background relay runs
 * @param relayInterval pause between relay runs
 * @param batchSize     most events sent per relay run
 * @param sendTimeout   how long to wait for Kafka to acknowledge one event
 */
@ConfigurationProperties("asset-api.events")
public record EventsProperties(
        String topic,
        int partitions,
        boolean relayEnabled,
        Duration relayInterval,
        int batchSize,
        Duration sendTimeout) {
}
