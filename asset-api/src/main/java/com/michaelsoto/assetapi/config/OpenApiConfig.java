/*
 * Programmer: Michael Soto
 * Date: 2026-12-02
 * Version: 0.2.0
 * Intent: Names and describes the API on the generated docs page (/swagger-ui.html).
 * Decision: springdoc builds the OpenAPI document from the controller itself, so the
 *           docs cannot fall out of date with the code. This class only adds the title,
 *           version and summary that the code cannot infer.
 */
package com.michaelsoto.assetapi.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    /**
     * Provides the API's title, version and description for the docs page.
     *
     * @return the OpenAPI header
     */
    @Bean
    public OpenAPI assetApiInfo() {
        return new OpenAPI().info(new Info()
                .title("asset-api")
                .version("0.2.0")
                .description("Tracks sports highlight clips from ingest to publishing. "
                        + "Errors are RFC 9457 problem details."));
    }
}
