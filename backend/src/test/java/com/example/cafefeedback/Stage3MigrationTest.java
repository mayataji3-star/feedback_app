package com.example.cafefeedback;

import java.nio.file.*;
import java.sql.*;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import static org.assertj.core.api.Assertions.*;

class Stage3MigrationTest extends PostgresIntegrationSupport {
    @Autowired DataSource database;

    final class Fixture implements AutoCloseable {
        final Connection connection = database.getConnection();
        final String schema = "migration_test_" + UUID.randomUUID().toString().replace("-", "");
        final DataSource isolated;
        final JdbcTemplate sql;
        Fixture() throws SQLException {
            connection.createStatement().execute("CREATE SCHEMA " + schema);
            connection.setSchema(schema);
            isolated = new SingleConnectionDataSource(connection, true);
            sql = new JdbcTemplate(isolated);
            Flyway.configure().dataSource(isolated).defaultSchema(schema).schemas(schema)
                .locations("classpath:db/migration").target("3").load().migrate();
        }
        Flyway v4() {
            Path staged = Path.of("stage3-migrations").toAbsolutePath();
            String[] locations = Files.exists(staged.resolve("V4__create_memberships_and_invitations.sql"))
                ? new String[]{"classpath:db/migration", "filesystem:" + staged}
                : new String[]{"classpath:db/migration"};
            return Flyway.configure().dataSource(isolated).defaultSchema(schema).schemas(schema)
                .locations(locations).target("4").load();
        }
        long user(String email, String at) {
            return sql.queryForObject("INSERT INTO users(email,password_hash,created_at) VALUES (?, ?, ?::timestamptz) RETURNING id",
                Long.class, email, "$2a$12$" + "a".repeat(53), at);
        }
        @Override public void close() throws SQLException {
            try {
                connection.setSchema("public");
                connection.createStatement().execute("DROP SCHEMA " + schema + " CASCADE");
            } finally { connection.close(); }
        }
    }

    @Test void preservesExistingAccountsFeedbackAndAuthorLinks() throws Exception {
        try (var f = new Fixture()) {
            long cafe = f.sql.queryForObject("SELECT id FROM cafes WHERE is_demo", Long.class);
            long later = f.user("later@example.com", "2026-12-02T10:00:00Z");
            long oldest = f.user("first@example.com", "2026-12-01T10:00:00Z");
            long tied = f.user("tie@example.com", "2026-12-01T10:00:00Z");
            f.sql.update("INSERT INTO feedback(cafe_id,request_id,comment,source,created_at,created_by) VALUES (?,gen_random_uuid(),'Legacy anonymous','OTHER',now(),NULL), (?,gen_random_uuid(),'Attributed','OTHER',now(),?)", cafe, cafe, later);
            var users = f.sql.queryForList("SELECT * FROM users ORDER BY id");
            var feedback = f.sql.queryForList("SELECT * FROM feedback ORDER BY id");
            f.v4().migrate();
            assertThat(f.sql.queryForList("SELECT * FROM users ORDER BY id")).isEqualTo(users);
            assertThat(f.sql.queryForList("SELECT * FROM feedback ORDER BY id")).isEqualTo(feedback);
            assertThat(f.sql.queryForObject("SELECT name FROM cafes WHERE id=?", String.class, cafe)).isEqualTo("Existing Cafe");
            assertThat(f.sql.queryForObject("SELECT count(*) FROM memberships", Long.class)).isEqualTo(3);
            assertThat(f.sql.queryForObject("SELECT user_id FROM memberships WHERE role='OWNER'", Long.class)).isEqualTo(oldest);
            assertThat(f.sql.queryForObject("SELECT role FROM memberships WHERE user_id=?", String.class, tied)).isEqualTo("MEMBER");
            assertThat(f.sql.queryForObject("SELECT count(*) FROM memberships WHERE cafe_id=?", Long.class, cafe)).isEqualTo(3);
            assertThat(f.sql.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_schema=? AND table_name='cafes' AND column_name='is_demo'", Long.class, f.schema)).isZero();
            f.v4().validate();
            assertThat(f.v4().migrate().migrationsExecuted).isZero();
        }
    }

    @Test void migratesWithoutExistingUsersAndPreservesAnonymousFeedback() throws Exception {
        try (var f = new Fixture()) {
            long cafe = f.sql.queryForObject("SELECT id FROM cafes", Long.class);
            f.sql.update("INSERT INTO feedback(cafe_id,request_id,comment,source,created_at) VALUES (?,gen_random_uuid(),'Old comment','OTHER',now())", cafe);
            f.v4().migrate();
            assertThat(f.sql.queryForObject("SELECT count(*) FROM memberships", Long.class)).isZero();
            assertThat(f.sql.queryForObject("SELECT count(*) FROM feedback WHERE created_by IS NULL", Long.class)).isEqualTo(1);
            assertThat(f.sql.queryForObject("SELECT count(*) FROM invitations", Long.class)).isZero();
        }
    }

    @Test void constrainsMembershipRolesOwnersAndInvitationHashes() throws Exception {
        try (var f = new Fixture()) {
            long owner = f.user("owner@example.com", "2026-12-01T10:00:00Z");
            long member = f.user("member@example.com", "2026-12-02T10:00:00Z");
            f.v4().migrate();
            long cafe = f.sql.queryForObject("SELECT cafe_id FROM memberships WHERE user_id=?", Long.class, owner);
            long otherCafe = f.sql.queryForObject("INSERT INTO cafes(name) VALUES ('Other Cafe') RETURNING id", Long.class);
            assertThatThrownBy(() -> f.sql.update("INSERT INTO memberships(user_id,cafe_id,role) VALUES (?,?,'MEMBER')", member, otherCafe)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            assertThatThrownBy(() -> f.sql.update("UPDATE memberships SET role='ADMIN' WHERE user_id=?", member)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            assertThatThrownBy(() -> f.sql.update("UPDATE memberships SET role='OWNER' WHERE user_id=?", member)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            assertThatThrownBy(() -> f.sql.update("INSERT INTO invitations(cafe_id,email,token_hash,invited_by) VALUES (?,'invite@example.com','raw-secret-token',?)", cafe, owner)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            f.sql.update("INSERT INTO invitations(cafe_id,email,token_hash,invited_by) VALUES (?,'invite@example.com',?,?)", cafe, "a".repeat(64), owner);
            assertThat(f.sql.queryForObject("SELECT expires_at-created_at=interval '168 hours' FROM invitations", Boolean.class)).isTrue();
            assertThatThrownBy(() -> f.sql.update("INSERT INTO invitations(cafe_id,email,token_hash,invited_by) VALUES (?,'other@example.com',?,?)", cafe, "a".repeat(64), owner)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            assertThatThrownBy(() -> f.sql.update("UPDATE invitations SET expires_at=created_at+interval '8 days'")).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        }
    }
}
