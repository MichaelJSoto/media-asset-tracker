/*
 * Programmer: Michael Soto
 * Date: 2026-12-04
 * Version: 0.5.0
 * Intent: Starts distribution-service, the second service in the media asset tracker.
 * Decision: A separate deployable from asset-api, written in Kotlin, that only talks to
 *           asset-api through Kafka events. Neither service calls the other or reads the
 *           other's database, so either one can be down or redeployed on its own.
 */
package com.michaelsoto.distribution

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication

@SpringBootApplication
@ConfigurationPropertiesScan
class DistributionServiceApplication

/** Entry point: starts the Spring application. */
fun main(args: Array<String>) {
    runApplication<DistributionServiceApplication>(*args)
}
