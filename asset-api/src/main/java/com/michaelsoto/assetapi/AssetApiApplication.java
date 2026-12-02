/*
 * Programmer: Michael Soto
 * Date: 2026-12-01
 * Version: 0.1.0
 * Intent: Entry point for asset-api, the service that tracks highlight clips
 *         from ingest to publishing.
 * Decision: Kept to the bare Spring Boot entry point for Milestone 1. Clip
 *           endpoints and status rules arrive in Milestone 2.
 */
package com.michaelsoto.assetapi;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class AssetApiApplication {

    /**
     * Starts the Spring application context and the embedded web server.
     *
     * @param args command-line arguments passed through to Spring Boot
     */
    public static void main(String[] args) {
        SpringApplication.run(AssetApiApplication.class, args);
    }
}
