package com.example.cafefeedback;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.PostgreSQLContainer;

@SpringBootTest
@AutoConfigureMockMvc
@Import(FeedbackIntegrationTest.FixedTime.class)
class FeedbackIntegrationTest {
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
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired FeedbackService service;
    long cafe;

    @BeforeEach
    void cleanIsolatedFixture() {
        jdbc.update("DELETE FROM feedback");
        jdbc.update("DELETE FROM cafes WHERE is_demo = FALSE");
        cafe = jdbc.queryForObject("SELECT id FROM cafes WHERE is_demo = TRUE", Long.class);
    }
    FeedbackRequest request(String comment) {
        return new FeedbackRequest(comment, FeedbackSource.IN_PERSON, FeedbackCategory.SERVICE, UUID.randomUUID());
    }
    String body(String comment) {
        return "{\"comment\":\"" + comment + "\",\"source\":\"IN_PERSON\",\"requestId\":\"" + UUID.randomUUID() + "\"}";
    }
    void seed(int count, OffsetDateTime at) {
        jdbc.update("""
            INSERT INTO feedback (cafe_id, request_id, comment, source, created_at)
            SELECT ?, gen_random_uuid(), 'Seed ' || n, 'OTHER', ? FROM generate_series(1, ?) n
            """, cafe, at, count);
    }
    @Test
    void flywayBuildsRealPostgresSchema() {
        assertThat(jdbc.queryForObject("SELECT version()", String.class)).contains("PostgreSQL 17");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE success", Long.class)).isEqualTo(2);
        assertThat(service.board().cafeName()).isEqualTo("Demo Café");
    }
    @Test
    void savesThroughHttpThenReadsBackFromDatabaseAndList() throws Exception {
        var response = mvc.perform(post("/api/feedback").contentType(MediaType.APPLICATION_JSON)
            .content(body("  Friendly staff  "))).andExpect(status().isCreated())
            .andExpect(jsonPath("$.comment").value("Friendly staff")).andReturn();
        assertThat(response.getResponse().getContentAsString()).contains("IN_PERSON");
        Long id = jdbc.queryForObject("SELECT id FROM feedback", Long.class);
        mvc.perform(get("/api/feedback/" + id)).andExpect(status().isOk())
            .andExpect(jsonPath("$.comment").value("Friendly staff"));
        mvc.perform(get("/api/feedback")).andExpect(status().isOk())
            .andExpect(jsonPath("$.entries[0].id").value(id))
            .andExpect(jsonPath("$.usedThisMonth").value(1));
        // A second independent read models a refresh: the value comes from PostgreSQL.
        assertThat(service.board().entries()).hasSize(1);
    }
    @Test
    void missingItemReturns404() throws Exception {
        mvc.perform(get("/api/feedback/9223372036854775807")).andExpect(status().isNotFound());
    }
    @Test
    void invalidInputsDoNotCreateRows() throws Exception {
        for (String json : List.of("{}", body("   "), body("x").replace("IN_PERSON", "invented"),
            body("x").replace("\"source\"", "\"cafeId\""), body("x".repeat(2001)))) {
            mvc.perform(post("/api/feedback").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isBadRequest());
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM feedback", Long.class)).isZero();
    }
    @Test
    void databaseRejectsInvalidValuesEvenWhenApiIsBypassed() {
        for (String source : List.of("unlisted", "")) {
            assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO feedback(cafe_id,request_id,comment,source,created_at)
                VALUES (?,gen_random_uuid(),'Hello',?,now())
                """, cafe, source)).isInstanceOf(DataIntegrityViolationException.class);
        }
        assertThatThrownBy(() -> jdbc.update("""
            INSERT INTO feedback(cafe_id,request_id,comment,source,created_at)
            VALUES (-999,gen_random_uuid(),'Hello','OTHER',now())
            """)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("""
            INSERT INTO feedback(cafe_id,request_id,comment,source,created_at)
            VALUES (?,gen_random_uuid(),'   ','OTHER',now())
            """, cafe)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("""
            INSERT INTO feedback(cafe_id,request_id,comment,source,category,created_at)
            VALUES (?,gen_random_uuid(),'Hello','OTHER','invented',now())
            """, cafe)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO cafes(name) VALUES (NULL)"))
            .isInstanceOf(DataIntegrityViolationException.class);
    }
    @Test
    void entry51IsRejectedAndOldFeedbackRemainsReadable() throws Exception {
        seed(49, OffsetDateTime.parse("2026-11-10T12:00:00Z"));
        mvc.perform(post("/api/feedback").contentType(MediaType.APPLICATION_JSON).content(body("Number 50")))
            .andExpect(status().isCreated());
        mvc.perform(post("/api/feedback").contentType(MediaType.APPLICATION_JSON).content(body("Number 51")))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.message").exists());
        assertThat(service.board().entries()).hasSize(50);
        assertThat(service.board().usedThisMonth()).isEqualTo(50);
    }
    @Test
    void calendarMonthUsesJordanBoundaryAndKeepsPreviousComments() {
        seed(50, OffsetDateTime.parse("2026-10-31T20:59:59Z")); // October 31 in Jordan
        seed(1, OffsetDateTime.parse("2026-10-31T21:00:00Z")); // November 1 in Jordan
        assertThat(service.board().usedThisMonth()).isEqualTo(1);
        assertThat(service.board().entries()).hasSize(51);
        assertThat(service.board().resetsAt().toInstant()).isEqualTo(Instant.parse("2026-11-30T21:00:00Z"));
    }
    @Test
    void unchangedRetryIsNotCountedTwiceEvenAtLimit() {
        seed(49, OffsetDateTime.parse("2026-11-10T12:00:00Z"));
        FeedbackRequest request = request("One submission");
        FeedbackEntry first = service.save(request);
        assertThat(service.save(request).id()).isEqualTo(first.id());
        assertThat(service.board().usedThisMonth()).isEqualTo(50);
        var changed = new FeedbackRequest("Changed", request.source(), request.category(), request.requestId());
        assertThatThrownBy(() -> service.save(changed)).isInstanceOf(ResponseStatusException.class);
    }
    @Test
    void otherCafeFeedbackIsNotListedOrFetched() throws Exception {
        long other = jdbc.queryForObject("INSERT INTO cafes(name) VALUES ('Other café') RETURNING id", Long.class);
        long id = jdbc.queryForObject("""
            INSERT INTO feedback(cafe_id,request_id,comment,source,created_at)
            VALUES (?,gen_random_uuid(),'Private to other cafe','OTHER',now()) RETURNING id
            """, Long.class, other);
        assertThat(service.board().entries()).isEmpty();
        mvc.perform(get("/api/feedback/" + id)).andExpect(status().isNotFound());
    }
    @Test
    void simultaneousSubmissionsCannotExceedLimit() throws Exception {
        seed(49, OffsetDateTime.parse("2026-11-10T12:00:00Z"));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        Callable<Boolean> submit = () -> {
            start.await();
            try { service.save(request("Concurrent submission")); return true; }
            catch (ResponseStatusException ex) {
                if (ex.getStatusCode().value() == 409) return false;
                throw ex;
            }
        };
        try {
            Future<Boolean> one = pool.submit(submit), two = pool.submit(submit);
            start.countDown();
            assertThat(List.of(one.get(10, TimeUnit.SECONDS), two.get(10, TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder(true, false);
            assertThat(service.board().usedThisMonth()).isEqualTo(50);
        } finally { pool.shutdownNow(); }
    }
}
