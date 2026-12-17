package com.example.cafefeedback;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import java.util.*;
import jakarta.servlet.http.Cookie;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.*;
import org.springframework.web.server.ResponseStatusException;

class CafeSignupIntegrationTest extends PostgresIntegrationSupport {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired UserAccountService accounts;
    @Autowired FeedbackService feedback;
    static final String PASSWORD = "Example password 123!";

    @BeforeEach void clean() {
        jdbc.update("DELETE FROM invitations");
        jdbc.update("DELETE FROM feedback");
        jdbc.update("DELETE FROM users");
        jdbc.update("DELETE FROM cafes");
    }
    Cookie csrf() throws Exception {
        return mvc.perform(get("/api/auth/csrf")).andExpect(status().isNoContent())
            .andReturn().getResponse().getCookie("XSRF-TOKEN");
    }
    ResultActions signup(Map<String,String> body) throws Exception {
        Cookie token = csrf();
        return mvc.perform(post("/api/auth/signup").cookie(token).header("X-XSRF-TOKEN", token.getValue())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }
    FeedbackRequest comment() {
        return new FeedbackRequest("Hello", FeedbackSource.OTHER, null, UUID.randomUUID());
    }
    @Test void signupCreatesNamedCafeAndExactlyOneOwnerMembership() throws Exception {
        signup(Map.of("email","MAYA@X.COM","password",PASSWORD,"cafeName","  Maya Cafe  "))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.email").value("maya@x.com"));
        long id = jdbc.queryForObject("SELECT id FROM users", Long.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cafes", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM memberships WHERE user_id=? AND role='OWNER'", Long.class,id)).isEqualTo(1);
        Cookie token = csrf();
        var login = mvc.perform(post("/api/auth/login").cookie(token).header("X-XSRF-TOKEN",token.getValue())
            .param("email","maya@x.com").param("password",PASSWORD)).andExpect(status().isOk()).andReturn();
        var session = (MockHttpSession) login.getRequest().getSession(false);
        mvc.perform(get("/api/feedback").session(session)).andExpect(status().isOk())
            .andExpect(jsonPath("$.cafeName").value("Maya Cafe"));
    }
    @Test void missingBlankAndOversizedCafeNamesCreateNothing() throws Exception {
        signup(Map.of("email","maya@x.com","password",PASSWORD)).andExpect(status().isBadRequest());
        for (String name:List.of("", "   ", "x".repeat(121))) {
            signup(Map.of("email","maya@x.com","password",PASSWORD,"cafeName",name)).andExpect(status().isBadRequest());
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users",Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cafes",Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM memberships",Long.class)).isZero();
    }
    @Test void duplicateEmailDoesNotCreateAnExtraCafe() throws Exception {
        accounts.create("maya@x.com", PASSWORD, "First Cafe");
        signup(Map.of("email","MAYA@X.COM","password",PASSWORD,"cafeName","Second Cafe"))
            .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users",Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cafes",Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM memberships",Long.class)).isEqualTo(1);
    }
    @Test void membershipFailureRollsBackUserAndCafeTogether() {
        jdbc.execute("ALTER TABLE memberships ADD CONSTRAINT test_reject_owner CHECK (role <> 'OWNER') NOT VALID");
        try {
            assertThatThrownBy(() -> accounts.create("rollback@x.com",PASSWORD,"Rollback Cafe"))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM users",Long.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM cafes",Long.class)).isZero();
        } finally { jdbc.execute("ALTER TABLE memberships DROP CONSTRAINT test_reject_owner"); }
    }
    @Test void newOwnersHaveSeparateBoardsAndPerCafeLimits() throws Exception {
        var a=accounts.create("a@x.com",PASSWORD,"Cafe A");
        var b=accounts.create("b@x.com",PASSWORD,"Cafe B");
        var entryB=feedback.save(comment(), b.id());
        assertThat(feedback.board(a.id()).entries()).isEmpty();
        assertThat(feedback.board(b.id()).entries()).extracting(FeedbackEntry::id).containsExactly(entryB.id());
        assertThatThrownBy(() -> feedback.get(entryB.id(),a.id())).isInstanceOfSatisfying(ResponseStatusException.class,
            e -> assertThat(e.getStatusCode().value()).isEqualTo(404));
        var principal = new AccountPrincipal(a.id(),a.email(),"unused",a.createdAt());
        mvc.perform(get("/api/feedback/"+entryB.id()).with(user(principal))).andExpect(status().isNotFound());
        long cafeA=jdbc.queryForObject("SELECT cafe_id FROM memberships WHERE user_id=?",Long.class,a.id());
        jdbc.update("INSERT INTO feedback(cafe_id,request_id,comment,source,created_at,created_by) SELECT ?,gen_random_uuid(),'Seed','OTHER',?::timestamptz,? FROM generate_series(1,50)",cafeA,"2026-11-15T12:00:00Z",a.id());
        assertThatThrownBy(() -> feedback.save(comment(),a.id())).isInstanceOfSatisfying(ResponseStatusException.class,
            e -> assertThat(e.getStatusCode().value()).isEqualTo(409));
        var saved=feedback.save(comment(),b.id());
        assertThat(jdbc.queryForObject("SELECT cafe_id FROM feedback WHERE id=?",Long.class,saved.id()))
            .isEqualTo(jdbc.queryForObject("SELECT cafe_id FROM memberships WHERE user_id=?",Long.class,b.id()));
    }
    @Test void removedMembershipIsCheckedOnNextRequestWithSameSession() throws Exception {
        var a=accounts.create("a@x.com",PASSWORD,"Cafe A");
        var token=csrf();
        var result=mvc.perform(post("/api/auth/login").cookie(token).header("X-XSRF-TOKEN",token.getValue())
            .param("email",a.email()).param("password",PASSWORD)).andExpect(status().isOk()).andReturn();
        var session=(MockHttpSession)result.getRequest().getSession(false);
        mvc.perform(get("/api/feedback").session(session)).andExpect(status().isOk());
        jdbc.update("DELETE FROM memberships WHERE user_id=?",a.id());
        mvc.perform(get("/api/feedback").session(session)).andExpect(status().isForbidden());
        mvc.perform(get("/api/options").session(session)).andExpect(status().isForbidden());
    }
}
