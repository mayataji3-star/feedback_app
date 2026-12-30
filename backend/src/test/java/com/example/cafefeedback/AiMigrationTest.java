package com.example.cafefeedback;

import static org.assertj.core.api.Assertions.*;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

class AiMigrationTest extends PostgresIntegrationSupport {
    @Autowired DataSource database;
    @Test void v5PreservesExistingStage4AccountsMembershipsFeedbackAndAuthors() throws Exception {
        try(var connection=database.getConnection()) {
            String schema="ai_upgrade_"+UUID.randomUUID().toString().replace("-","");
            connection.createStatement().execute("CREATE SCHEMA "+schema);
            connection.setSchema(schema);
            var source=new SingleConnectionDataSource(connection,true);
            var jdbc=new JdbcTemplate(source);
            try {
                Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema).target("4").load().migrate();
                long cafe=jdbc.queryForObject("INSERT INTO cafes(name) VALUES ('Existing real cafe') RETURNING id",Long.class);
                String hash="$2a$12$"+"a".repeat(53);
                long owner=jdbc.queryForObject("INSERT INTO users(email,password_hash) VALUES ('legacy@x.com',?) RETURNING id",Long.class,hash);
                jdbc.update("INSERT INTO memberships(user_id,cafe_id,role) VALUES (?,?,'OWNER')",owner,cafe);
                long feedback=jdbc.queryForObject("INSERT INTO feedback(cafe_id,request_id,comment,source,created_by,created_at) VALUES (?,?,?,'OTHER',?,CURRENT_TIMESTAMP) RETURNING id",
                    Long.class,cafe,UUID.randomUUID(),"Existing saved comment",owner);
                var flyway=Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema).load();
                assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
                assertThat(jdbc.queryForObject("SELECT password_hash FROM users WHERE id=?",String.class,owner)).isEqualTo(hash);
                assertThat(jdbc.queryForObject("SELECT role FROM memberships WHERE user_id=?",String.class,owner)).isEqualTo("OWNER");
                assertThat(jdbc.queryForObject("SELECT comment FROM feedback WHERE id=?",String.class,feedback)).isEqualTo("Existing saved comment");
                assertThat(jdbc.queryForObject("SELECT created_by FROM feedback WHERE id=?",Long.class,feedback)).isEqualTo(owner);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM weekly_summaries",Long.class)).isZero();
                assertThat(flyway.migrate().migrationsExecuted).isZero();
            } finally {
                connection.setSchema("public");connection.createStatement().execute("DROP SCHEMA "+schema+" CASCADE");
            }
        }
    }
}
