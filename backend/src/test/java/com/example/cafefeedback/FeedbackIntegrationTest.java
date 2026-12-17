package com.example.cafefeedback;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

class FeedbackIntegrationTest extends PostgresIntegrationSupport {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired FeedbackService service;
    @Autowired UserAccountService accounts;
    @Autowired org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;
    @Autowired org.springframework.web.context.WebApplicationContext context;
    long fixtureUserId;
    long cafe;

    @BeforeEach
    void cleanIsolatedFixture() {
        jdbc.update("DELETE FROM invitations");
        jdbc.update("DELETE FROM feedback");
        jdbc.update("DELETE FROM users");
        jdbc.update("DELETE FROM cafes");
        UserAccount fixture = accounts.create("fixture@x.com", "Fixture password 123!", "Test Cafe");
        fixtureUserId = fixture.id();
        cafe = jdbc.queryForObject("SELECT cafe_id FROM memberships WHERE user_id=?", Long.class, fixtureUserId);
        var principal = new AccountPrincipal(fixture.id(), fixture.email(), "unused", fixture.createdAt());
        mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup(context)
            .apply(org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity())
            .defaultRequest(get("/")
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user(principal))
                .cookie(new jakarta.servlet.http.Cookie("XSRF-TOKEN", "feedback-test-token"))
                .header("X-XSRF-TOKEN", "feedback-test-token"))
            .build();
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
        assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE success", Long.class)).isEqualTo(4);
        assertThat(service.board(fixtureUserId).cafeName()).isEqualTo("Test Cafe");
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
        assertThat(service.board(fixtureUserId).entries()).hasSize(1);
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
        assertThat(service.board(fixtureUserId).entries()).hasSize(50);
        assertThat(service.board(fixtureUserId).usedThisMonth()).isEqualTo(50);
    }
    @Test
    void calendarMonthUsesJordanBoundaryAndKeepsPreviousComments() {
        seed(50, OffsetDateTime.parse("2026-10-31T20:59:59Z")); // October 31 in Jordan
        seed(1, OffsetDateTime.parse("2026-10-31T21:00:00Z")); // November 1 in Jordan
        assertThat(service.board(fixtureUserId).usedThisMonth()).isEqualTo(1);
        assertThat(service.board(fixtureUserId).entries()).hasSize(51);
        assertThat(service.board(fixtureUserId).resetsAt().toInstant()).isEqualTo(Instant.parse("2026-11-30T21:00:00Z"));
    }
    @Test
    void unchangedRetryIsNotCountedTwiceEvenAtLimit() {
        seed(49, OffsetDateTime.parse("2026-11-10T12:00:00Z"));
        FeedbackRequest request = request("One submission");
        FeedbackEntry first = service.save(request, fixtureUserId);
        assertThat(service.save(request, fixtureUserId).id()).isEqualTo(first.id());
        assertThat(service.board(fixtureUserId).usedThisMonth()).isEqualTo(50);
        var changed = new FeedbackRequest("Changed", request.source(), request.category(), request.requestId());
        assertThatThrownBy(() -> service.save(changed, fixtureUserId)).isInstanceOf(ResponseStatusException.class);
    }
    @Test
    void otherCafeFeedbackIsNotListedOrFetched() throws Exception {
        long other = jdbc.queryForObject("INSERT INTO cafes(name) VALUES ('Other café') RETURNING id", Long.class);
        long id = jdbc.queryForObject("""
            INSERT INTO feedback(cafe_id,request_id,comment,source,created_at)
            VALUES (?,gen_random_uuid(),'Private to other cafe','OTHER',now()) RETURNING id
            """, Long.class, other);
        assertThat(service.board(fixtureUserId).entries()).isEmpty();
        mvc.perform(get("/api/feedback/" + id)).andExpect(status().isNotFound());
    }
    @Test
    void simultaneousSubmissionsCannotExceedLimit() throws Exception {
        seed(49, OffsetDateTime.parse("2026-11-10T12:00:00Z"));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        Callable<Boolean> submit = () -> {
            start.await();
            try { service.save(request("Concurrent submission"), fixtureUserId); return true; }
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
            assertThat(service.board(fixtureUserId).usedThisMonth()).isEqualTo(50);
        } finally { pool.shutdownNow(); }
    }

    @Test
    void accountCreationStoresOnlySaltedBcryptHashes() {
        UserAccount account = accounts.create(" Maya@x.com ", "Example password 123!", "Test Cafe");
        assertThat(account.email()).isEqualTo("maya@x.com");
        assertThat(account.createdAt().toInstant()).isEqualTo(Instant.parse("2026-11-15T12:00:00Z"));
        String stored = jdbc.queryForObject("SELECT password_hash FROM users WHERE id = ?", String.class, account.id());
        assertThat(stored).startsWith("$2a$12$").isNotEqualTo("Example password 123!");
        assertThat(passwordEncoder.matches("Example password 123!", stored)).isTrue();
        assertThat(passwordEncoder.matches("Wrong password", stored)).isFalse();
        UserAccount another = accounts.create("another@x.com", "Example password 123!", "Test Cafe");
        assertThat(jdbc.queryForObject("SELECT password_hash FROM users WHERE id = ?", String.class, another.id()))
            .isNotEqualTo(stored);
        assertThat(account.toString()).doesNotContain(stored, "Example password 123!");
    }

    @Test
    void databaseEmailUniquenessIgnoresCaseEvenWithoutTheService() {
        UserAccount account = accounts.create("Maya@x.com", "Example password 123!", "Test Cafe");
        String hash = jdbc.queryForObject("SELECT password_hash FROM users WHERE id = ?", String.class, account.id());
        assertThatThrownBy(() -> jdbc.update("INSERT INTO users(email,password_hash) VALUES (?,?)", "MAYA@X.COM", hash))
            .isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
        assertThatThrownBy(() -> accounts.create("MAYA@X.COM", "Another password", "Test Cafe"))
            .isInstanceOf(UserAccountService.EmailAlreadyRegisteredException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email = 'maya@x.com'", Long.class)).isEqualTo(1);
    }

    @Test
    void databaseRejectsPlaintextPasswordStorage() {
        assertThatThrownBy(() -> jdbc.update("INSERT INTO users(email,password_hash) VALUES (?,?)", "maya@x.com", "plaintext"))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email = 'maya@x.com'", Long.class)).isZero();
    }

    @Test
    void feedbackAuthorIsOptionalButMustReferenceAnExistingUser() {
        seed(1, OffsetDateTime.parse("2026-11-10T12:00:00Z"));
        FeedbackEntry entry = service.get(jdbc.queryForObject("SELECT id FROM feedback", Long.class), fixtureUserId);
        assertThat(jdbc.queryForObject("SELECT created_by FROM feedback WHERE id = ?", Long.class, entry.id())).isNull();
        UserAccount author = accounts.create("author@x.com", "Example password 123!", "Test Cafe");
        jdbc.update("UPDATE feedback SET created_by = ? WHERE id = ?", author.id(), entry.id());
        assertThat(jdbc.queryForObject("SELECT created_by FROM feedback WHERE id = ?", Long.class, entry.id())).isEqualTo(author.id());
        assertThatThrownBy(() -> jdbc.update("UPDATE feedback SET created_by = -999 WHERE id = ?", entry.id()))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM users WHERE id = ?", author.id()))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void upgradingFromV2PreservesExistingFeedbackWithoutInventingAnAuthor() {
        String schema = "upgrade_" + UUID.randomUUID().toString().replace("-", "");
        try {
            org.flywaydb.core.Flyway.configure().dataSource(jdbc.getDataSource())
                .schemas(schema).defaultSchema(schema).target("2").load().migrate();
            long cafeId = jdbc.queryForObject("SELECT id FROM " + schema + ".cafes WHERE is_demo", Long.class);
            long entryId = jdbc.queryForObject("INSERT INTO " + schema + ".feedback "
                + "(cafe_id,request_id,comment,source,created_at) VALUES (?,gen_random_uuid(),'Existing feedback','OTHER',now()) RETURNING id",
                Long.class, cafeId);
            org.flywaydb.core.Flyway.configure().dataSource(jdbc.getDataSource())
                .schemas(schema).defaultSchema(schema).load().migrate();
            assertThat(jdbc.queryForObject("SELECT comment FROM " + schema + ".feedback WHERE id = ?", String.class, entryId))
                .isEqualTo("Existing feedback");
            assertThat(jdbc.queryForObject("SELECT created_by FROM " + schema + ".feedback WHERE id = ?", Long.class, entryId)).isNull();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + schema + ".users", Long.class)).isZero();
        } finally {
            jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
    }

    @Test
    void feedbackResponsesIncludeTheOriginalAuthorsEmail() throws Exception {
        UserAccount author = accounts.create("author2@x.com", "Example password 123!", "Test Cafe");
        jdbc.update("DELETE FROM memberships WHERE user_id=?", author.id());
        jdbc.update("INSERT INTO memberships(user_id,cafe_id,role) VALUES (?,?,'MEMBER')", author.id(), cafe);
        FeedbackEntry saved = service.save(request("By another signed-in user"), author.id());
        assertThat(saved.authorEmail()).isEqualTo("author2@x.com");
        assertThat(service.get(saved.id(), author.id()).authorEmail()).isEqualTo("author2@x.com");
        mvc.perform(get("/api/feedback")).andExpect(status().isOk())
            .andExpect(jsonPath("$.entries[0].authorEmail").value("author2@x.com"))
            .andExpect(jsonPath("$.entries[0].passwordHash").doesNotExist());
        mvc.perform(get("/api/feedback/" + saved.id())).andExpect(status().isOk())
            .andExpect(jsonPath("$.authorEmail").value("author2@x.com"));
        FeedbackRequest retry = request("Safe author on retry");
        FeedbackEntry first = service.save(retry, author.id());
        assertThat(service.save(retry, author.id()).authorEmail()).isEqualTo(first.authorEmail());
    }

    @Test
    void legacyFeedbackRemainsVisibleWithoutInventingAnAuthor() throws Exception {
        seed(1, OffsetDateTime.parse("2026-11-10T12:00:00Z"));
        FeedbackEntry legacy = service.board(fixtureUserId).entries().getFirst();
        assertThat(legacy.authorEmail()).isNull();
        assertThat(service.get(legacy.id(), fixtureUserId).authorEmail()).isNull();
        mvc.perform(get("/api/feedback")).andExpect(status().isOk())
            .andExpect(jsonPath("$.entries.length()").value(1))
            .andExpect(jsonPath("$.entries[0].authorEmail").isEmpty());
    }
}
