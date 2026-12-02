/*
 * Programmer: Michael Soto
 * Date: 2026-12-01
 * Version: 0.1.0
 * Intent: Smoke tests proving the application starts and can reach PostgreSQL.
 * Decision: The health endpoint is checked for both the app and the database,
 *           because "the app starts" alone would pass even with a broken
 *           database connection. These tests need PostgreSQL running
 *           (docker compose up -d locally, a service container in CI).
 */
package com.michaelsoto.assetapi;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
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
