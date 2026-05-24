package com.ledger.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI eventLedgerOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("Event Ledger API")
                        .description("Financial transaction event management API with idempotency and out-of-order tolerance.")
                        .version("1.0.0")
                        .contact(new Contact()
                                .name("Event Ledger")
                                .email("api@event-ledger.com")));
    }
}

