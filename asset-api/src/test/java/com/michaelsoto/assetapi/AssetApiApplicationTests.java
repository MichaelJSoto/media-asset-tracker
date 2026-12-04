/*
 * Programmer: Michael Soto
 * Date: 2026-12-03
 * Version: 0.4.0
 * Intent: Smoke tests proving the application starts and can reach PostgreSQL and Kafka.
 * Decision: The health endpoint is checked for both the app and the database,
 *           because "the app starts" alone would pass even with a broken
 *           database connection. These tests need PostgreSQL running
 *           (docker compose up -d postgres locally, a service container in CI)
 *           and Docker for the Kafka test container.
 */
package com.michaelsoto.assetapi;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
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
}
