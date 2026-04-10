package com.wallet.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class OpenApiConfig {

    @Value("${server.servlet.context-path:/api}")
    private String contextPath;

    @Bean
    public OpenAPI walletServiceOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("Wallet Service API")
                        .description("""
                                Production-grade digital wallet service supporting deposits, withdrawals,
                                balance enquiries, and full transaction history.

                                **Concurrency model:** Every write operation acquires a PostgreSQL
                                `SELECT … FOR UPDATE` row-level lock, serialising concurrent requests
                                on the same wallet. A JPA `@Version` column provides a second safety
                                net against optimistic-lock conflicts.

                                **Idempotency:** Supply a unique `referenceId` on any deposit or
                                withdrawal to guarantee exactly-once processing.
                                """)
                        .version("1.0.0")
                        .contact(new Contact()
                                .name("Wallet Service Team")
                                .email("wallet-team@example.com"))
                        .license(new License()
                                .name("MIT License")
                                .url("https://opensource.org/licenses/MIT")))
                .servers(List.of(
                        new Server().url("http://localhost:8080" + contextPath)
                                .description("Local development"),
                        new Server().url("https://api.example.com" + contextPath)
                                .description("Production")));
    }
}
