package com.example.cafefeedback;

import java.time.*;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.test.context.*;
import org.testcontainers.containers.PostgreSQLContainer;

@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresIntegrationSupport.FixedTime.class)
abstract class PostgresIntegrationSupport {
    // This fixture never uses the application's normal database settings.
    // Local defaults start a disposable PostgreSQL 17 container, which is stopped at JVM exit.
    static PostgreSQLContainer<?> container;
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        String url = System.getenv("TEST_DATABASE_URL");
        if (url == null || url.isBlank()) {
            container = new PostgreSQLContainer<>("postgres:17-alpine")
                .withDatabaseName("feedback_test").withUsername("test").withPassword("test");
            container.start();
            properties.add("spring.datasource.url", container::getJdbcUrl);
            properties.add("spring.datasource.username", container::getUsername);
            properties.add("spring.datasource.password", container::getPassword);
        } else {
            if (!url.matches("jdbc:postgresql://[^/]+/[a-zA-Z0-9_]+_test")) {
                throw new IllegalArgumentException("TEST_DATABASE_URL must name an isolated database ending in _test.");
            }
            properties.add("spring.datasource.url", () -> url);
            properties.add("spring.datasource.username", () -> System.getenv("TEST_DATABASE_USERNAME"));
            properties.add("spring.datasource.password", () -> System.getenv("TEST_DATABASE_PASSWORD"));
        }
    }
    @TestConfiguration
    static class FixedTime {
        @Bean @Primary Clock testClock() {
            return Clock.fixed(Instant.parse("2026-11-15T12:00:00Z"), ZoneOffset.UTC);
        }
    }
}
