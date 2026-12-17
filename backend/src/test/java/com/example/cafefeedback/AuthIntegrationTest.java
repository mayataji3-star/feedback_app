package com.example.cafefeedback;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.List;
import java.util.UUID;
import jakarta.servlet.http.Cookie;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.*;

class AuthIntegrationTest extends PostgresIntegrationSupport {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired PasswordEncoder passwords;
    @Autowired UserAccountService accounts;
    static final String PASSWORD = "Example password 123!";
    record Token(MockHttpSession session, Cookie cookie) {
        String header() { return "X-XSRF-TOKEN"; }
        String value() { return cookie.getValue(); }
    }

    @BeforeEach void clearDatabase() {
        jdbc.update("DELETE FROM invitations");
        jdbc.update("DELETE FROM feedback");
        jdbc.update("DELETE FROM users");
    }
    Token token(MockHttpSession session) throws Exception {
        MockHttpSession current = session == null ? new MockHttpSession() : session;
        MvcResult result = mvc.perform(get("/api/auth/csrf").session(current))
            .andExpect(status().isNoContent()).andReturn();
        Cookie cookie = result.getResponse().getCookie("XSRF-TOKEN");
        assertThat(cookie).isNotNull();
        assertThat(cookie.isHttpOnly()).isFalse();
        return new Token(current, cookie);
    }
    ResultActions signup(String email, String password) throws Exception {
        Token csrf = token(null);
        String body = json.writeValueAsString(java.util.Map.of("email", email, "password", password, "cafeName", "Test Cafe"));
        return mvc.perform(post("/api/auth/signup").session(csrf.session()).cookie(csrf.cookie()).header(csrf.header(), csrf.value())
            .contentType(MediaType.APPLICATION_JSON).content(body));
    }
    ResultActions login(Token csrf, String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").session(csrf.session()).cookie(csrf.cookie()).header(csrf.header(), csrf.value())
            .contentType(MediaType.APPLICATION_FORM_URLENCODED).param("email", email).param("password", password));
    }
    MockHttpSession authenticated() throws Exception {
        accounts.create("maya@x.com", PASSWORD, "Test Cafe");
        var result = login(token(null), "maya@x.com", PASSWORD).andExpect(status().isOk()).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }
    String feedback() {
        return "{\"comment\":\"Authenticated feedback\",\"source\":\"IN_PERSON\",\"requestId\":\"" + UUID.randomUUID() + "\"}";
    }

    @Test void signupRequiresTwelveCharactersAndHonorsBcryptByteLimit() throws Exception {
        for (String password : List.of("x".repeat(11), "😀".repeat(6), "é".repeat(37))) {
            signup("maya@x.com", password).andExpect(status().isBadRequest());
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users", Long.class)).isZero();
        signup("maya@x.com", "Abcdef12345!").andExpect(status().isCreated())
            .andExpect(jsonPath("$.email").value("maya@x.com"))
            .andExpect(jsonPath("$.password").doesNotExist()).andExpect(jsonPath("$.passwordHash").doesNotExist());
        String hash = jdbc.queryForObject("SELECT password_hash FROM users", String.class);
        assertThat(passwords.matches("Abcdef12345!", hash)).isTrue();
    }

    @Test void signupRejectsCaseInsensitiveDuplicateEmail() throws Exception {
        signup("Maya@x.com", PASSWORD).andExpect(status().isCreated());
        signup("MAYA@X.COM", PASSWORD).andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("An account with this email already exists."));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users", Long.class)).isEqualTo(1);
    }

    @Test void wrongEmailAndWrongPasswordHaveIdenticalErrors() throws Exception {
        accounts.create("maya@x.com", PASSWORD, "Test Cafe");
        String unknown = login(token(null), "unknown@x.com", PASSWORD).andExpect(status().isUnauthorized())
            .andReturn().getResponse().getContentAsString();
        String incorrect = login(token(null), "maya@x.com", "Wrong password 123!").andExpect(status().isUnauthorized())
            .andReturn().getResponse().getContentAsString();
        String oversized = login(token(null), "maya@x.com", "x".repeat(100)).andExpect(status().isUnauthorized())
            .andReturn().getResponse().getContentAsString();
        assertThat(unknown).isEqualTo(incorrect).isEqualTo(oversized);
        assertThat(json.readTree(unknown).get("message").asText()).isEqualTo("Email or password is incorrect.");
    }

    @Test void loginRotatesSessionAndCurrentUserPersistsAcrossRequests() throws Exception {
        UserAccount account = accounts.create("maya@x.com", PASSWORD, "Test Cafe");
        Token csrf = token(null);
        String before = csrf.session().getId();
        MvcResult login = login(csrf, "MAYA@X.COM", PASSWORD).andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(account.id())).andExpect(jsonPath("$.email").value("maya@x.com"))
            .andExpect(jsonPath("$.password").doesNotExist()).andExpect(jsonPath("$.token").doesNotExist()).andReturn();
        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
        assertThat(session.getId()).isNotEqualTo(before);
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(account.id()));
        mvc.perform(get("/api/feedback").session(session)).andExpect(status().isOk());
    }

    @Test void anonymousUsersCannotReadOrWriteFeedback() throws Exception {
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/feedback")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/feedback/1")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/feedback").contentType(MediaType.APPLICATION_JSON).content(feedback()))
            .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/options")).andExpect(status().isUnauthorized());
        Token csrf = token(null);
        mvc.perform(post("/api/feedback").session(csrf.session()).cookie(csrf.cookie()).header(csrf.header(), csrf.value())
            .contentType(MediaType.APPLICATION_JSON).content(feedback())).andExpect(status().isUnauthorized());
        for (var request : List.of(put("/api/feedback/1"), delete("/api/feedback/1"))) {
            mvc.perform(request).andExpect(status().isUnauthorized());
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM feedback", Long.class)).isZero();
    }

    @Test void signupLoginLogoutAndFeedbackRequireCsrf() throws Exception {
        mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON)
            .content("{\"email\":\"maya@x.com\",\"password\":\"Example password 123!\"}"))
            .andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/login").param("email", "maya@x.com").param("password", PASSWORD))
            .andExpect(status().isForbidden());
        MockHttpSession session = authenticated();
        mvc.perform(post("/api/auth/logout").session(session)).andExpect(status().isForbidden());
        mvc.perform(post("/api/feedback").session(session).contentType(MediaType.APPLICATION_JSON).content(feedback()))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isOk());
    }

    @Test void loginRefreshesCsrfAndFeedbackAuthorComesFromSession() throws Exception {
        UserAccount account = accounts.create("maya@x.com", PASSWORD, "Test Cafe");
        Token before = token(null);
        MockHttpSession session = (MockHttpSession) login(before, "maya@x.com", PASSWORD)
            .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
        Token after = token(session);
        assertThat(after.value()).isNotEqualTo(before.value());
        mvc.perform(post("/api/feedback").session(session).cookie(after.cookie()).header(before.header(), before.value())
            .contentType(MediaType.APPLICATION_JSON).content(feedback())).andExpect(status().isForbidden());
        mvc.perform(post("/api/feedback").session(session).cookie(after.cookie()).header(after.header(), after.value())
            .param("created_by", "999").param("createdBy", "999")
            .contentType(MediaType.APPLICATION_JSON).content(feedback())).andExpect(status().isCreated())
            .andExpect(jsonPath("$.authorEmail").value(account.email()));
        assertThat(jdbc.queryForObject("SELECT created_by FROM feedback", Long.class)).isEqualTo(account.id());
        for (String field : List.of("createdBy", "created_by", "userId")) {
            String forged = feedback().replace("{", "{\"" + field + "\":999,");
            mvc.perform(post("/api/feedback").session(session).cookie(after.cookie()).header(after.header(), after.value())
                .contentType(MediaType.APPLICATION_JSON).content(forged)).andExpect(status().isBadRequest());
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM feedback", Long.class)).isEqualTo(1);
    }

    @Test void logoutInvalidatesSessionAndFreshTokenAllowsAnotherLogin() throws Exception {
        MockHttpSession session = authenticated();
        Token before = token(session);
        mvc.perform(post("/api/auth/logout").session(session).cookie(before.cookie()).header(before.header(), before.value()))
            .andExpect(status().isNoContent()).andExpect(cookie().maxAge("JSESSIONID", 0))
            .andExpect(cookie().maxAge("XSRF-TOKEN", 0));
        assertThat(session.isInvalid()).isTrue();
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        login(token(null), "maya@x.com", PASSWORD).andExpect(status().isOk());
    }

    @Test void getLogoutDoesNotEndSession() throws Exception {
        MockHttpSession session = authenticated();
        mvc.perform(get("/api/auth/logout").session(session));
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isOk());
    }

    @Test void malformedAndMissingSignupFieldsAreRejected() throws Exception {
        for (String body : List.of("{}", "{\"email\":\"bad\",\"password\":\"Example password 123!\"}", "not json")) {
            Token csrf = token(null);
            mvc.perform(post("/api/auth/signup").session(csrf.session()).cookie(csrf.cookie()).header(csrf.header(), csrf.value())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users", Long.class)).isZero();
    }

    @Test void healthRemainsPublic() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test void csrfCookieAndHeaderDoNotAuthenticateAnAnonymousUser() throws Exception {
        Token csrf = token(null);
        mvc.perform(post("/api/feedback").cookie(csrf.cookie()).header(csrf.header(), csrf.value())
            .contentType(MediaType.APPLICATION_JSON).content(feedback())).andExpect(status().isUnauthorized());
    }

    @Test void authenticatedSaveRejectsCookieWithoutHeaderAndHeaderWithoutCookie() throws Exception {
        MockHttpSession session = authenticated();
        Token csrf = token(session);
        mvc.perform(post("/api/feedback").session(session).cookie(csrf.cookie())
            .contentType(MediaType.APPLICATION_JSON).content(feedback())).andExpect(status().isForbidden());
        mvc.perform(post("/api/feedback").session(session).header(csrf.header(), csrf.value())
            .contentType(MediaType.APPLICATION_JSON).content(feedback())).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM feedback", Long.class)).isZero();
    }
}
