/*
 * Programmer: Michael Soto
 * Date: 2026-12-04
 * Version: 0.6.0
 * Intent: Smoke tests proving the application starts and can reach PostgreSQL and Kafka.
 * Decision: The health endpoint is checked for both the app and the database,
 *           because "the app starts" alone would pass even with a broken
 *           database connection. These tests need PostgreSQL running
 *           (docker compose up -d postgres locally, a service container in CI)
 *           and Docker for the Kafka test container. The probe and Prometheus tests check
 *           what an orchestrator and a monitoring system would read. Spring turns metric
 *           export off in tests by default, so @AutoConfigureMetrics turns Prometheus on.
 */
package com.michaelsoto.assetapi;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureMetrics
@Import(TestcontainersConfiguration.class)
class AssetApiApplicationTests {

    @Autowired
    private MockMvc mockMvc;

    /** Fails if the Spring context cannot start, for example a bad setting. */
    @Test
    void contextLoads() {
    }

    /** Confirms the health endpoint reports the app and the database as UP. */
    @Test
    void healthEndpointReportsDatabaseUp() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components.db.status").value("UP"));
    }

    /** Confirms the health endpoint includes the outbox check, with its pending count. */
    @Test
    void healthEndpointIncludesTheOutbox() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(jsonPath("$.components.outbox.status").value("UP"))
                .andExpect(jsonPath("$.components.outbox.details.pending").isNumber());
    }

    /** Confirms the liveness and readiness probes answer UP, and readiness checks the database. */
    @Test
    void probesReportUp() throws Exception {
        mockMvc.perform(get("/actuator/health/liveness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components.db.status").value("UP"));
    }

    /** Confirms Prometheus can scrape the outbox gauges, tagged with the application's name. */
    @Test
    void prometheusEndpointPublishesOutboxMetrics() throws Exception {
        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("outbox_pending{application=\"asset-api\"")))
                .andExpect(content().string(containsString("outbox_oldest_age_seconds")));
    }
}
