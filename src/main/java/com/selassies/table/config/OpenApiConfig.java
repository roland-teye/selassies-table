package com.selassies.table.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI selassiesTableOpenApi() {
        return new OpenAPI().info(new Info()
                .title("Selassie's Table API")
                .version("2.0")
                .description("""
                        Tables and reservations for Selassie's Table.

                        **`/api/v2/reservations`** is the retry-safe booking API. Send a new UUID as the \
                        `Idempotency-Key` header for each booking attempt, and the same key on every retry \
                        of that attempt: a retry returns the original `201` instead of creating a duplicate.

                        **`/api/reservations`** (v1) is unchanged for the current booking app. Cancelled \
                        reservations are hidden from it.
                    
                        **Security:** this API has no authentication. Responses include guest names and phone numbers, so \
                        it must run behind the restaurant's own gateway and must not be exposed publicly as it is."""));
    }
}