package com.example.cafefeedback;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.*;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.server.ResponseStatusException;

class InvitationRejoinIntegrationTest extends PostgresIntegrationSupport {
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccountService accounts;
    @Autowired InvitationService invitations;
    @Autowired TeamService team;
    @Autowired FeedbackService feedback;
    @Autowired MockMvc mvc;
    UserAccount owner,member,otherOwner;
    long cafe,otherCafe;
    static final String PASSWORD="Example password 123!";
    @BeforeEach void clean() {
        jdbc.update("DELETE FROM invitations"); jdbc.update("DELETE FROM feedback");
        jdbc.update("DELETE FROM users"); jdbc.update("DELETE FROM cafes");
        owner=accounts.create("owner@x.com",PASSWORD,"Cafe A");
        cafe=jdbc.queryForObject("SELECT cafe_id FROM memberships WHERE user_id=?",Long.class,owner.id());
        member=accounts.createMember("member@x.com",PASSWORD,cafe);
        otherOwner=accounts.create("other@x.com",PASSWORD,"Cafe B");
        otherCafe=jdbc.queryForObject("SELECT cafe_id FROM memberships WHERE user_id=?",Long.class,otherOwner.id());
    }
    MockHttpServletRequestBuilder csrf(MockHttpServletRequestBuilder request) {
        return request.cookie(new Cookie("XSRF-TOKEN","rejoin-test-token")).header("X-XSRF-TOKEN","rejoin-test-token");
    }
    MockHttpServletRequestBuilder as(UserAccount account,MockHttpServletRequestBuilder request) {
        return request.with(user(new AccountPrincipal(account.id(),account.email(),"unused",account.createdAt())));
    }
    String token(InvitationService.Created invite) { return invite.invitePath().split("#invite=",2)[1]; }
    String reinvite() {
        team.remove(owner.id(),member.id());
        return token(invitations.create(owner.id(),"MEMBER@X.COM"));
    }
    MockHttpServletRequestBuilder accept(String token) {
        return csrf(post("/api/invitations/accept")).contentType(MediaType.APPLICATION_JSON)
            .content("{\"token\":\""+token+"\"}");
    }
    @Test void removedMemberRejoinsOnSameSessionWithSameAccountPasswordAndOldFeedback() throws Exception {
        var entry=feedback.save(new FeedbackRequest("Old staff feedback",FeedbackSource.OTHER,null,UUID.randomUUID()),member.id());
        String hash=jdbc.queryForObject("SELECT password_hash FROM users WHERE id=?",String.class,member.id());
        var login=mvc.perform(csrf(post("/api/auth/login")).param("email",member.email()).param("password",PASSWORD))
            .andExpect(status().isOk()).andReturn();
        var session=(MockHttpSession)login.getRequest().getSession(false);
        String token=reinvite();
        // Creating or previewing a link never restores access by itself.
        mvc.perform(get("/api/feedback").session(session)).andExpect(status().isForbidden());
        mvc.perform(csrf(post("/api/auth/invitation")).contentType(MediaType.APPLICATION_JSON).content("{\"token\":\""+token+"\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.existingAccount").value(true));
        mvc.perform(get("/api/team").session(session)).andExpect(status().isForbidden());
        mvc.perform(accept(token).session(session)).andExpect(status().isNoContent());
        mvc.perform(get("/api/feedback").session(session)).andExpect(status().isOk())
            .andExpect(jsonPath("$.role").value("MEMBER")).andExpect(jsonPath("$.entries[0].authorEmail").value(member.email()));
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(member.id()));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users",Long.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT password_hash FROM users WHERE id=?",String.class,member.id())).isEqualTo(hash);
        assertThat(jdbc.queryForObject("SELECT created_by FROM feedback WHERE id=?",Long.class,entry.id())).isEqualTo(member.id());
        assertThat(jdbc.queryForObject("SELECT cafe_id FROM memberships WHERE user_id=?",Long.class,member.id())).isEqualTo(cafe);
        mvc.perform(accept(token).session(session)).andExpect(status().isBadRequest());
        // The original password still logs in after returning.
        mvc.perform(csrf(post("/api/auth/login")).param("email",member.email()).param("password",PASSWORD)).andExpect(status().isOk());
    }
    @Test void existingAccountMustLogInInsteadOfCreatingDuplicateAccountOrChangingPassword() throws Exception {
        String token=reinvite();
        mvc.perform(csrf(post("/api/auth/signup")).contentType(MediaType.APPLICATION_JSON)
            .content("{\"email\":\"member@x.com\",\"password\":\"Replacement password 123!\",\"invitationToken\":\""+token+"\"}"))
            .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT used_at FROM invitations",OffsetDateTime.class)).isNull();
        mvc.perform(as(member,accept(token))).andExpect(status().isNoContent());
    }
    @Test void invitingAnAccountAlreadyInAnyCafeIsRejected() throws Exception {
        for(var account:List.of(member,owner,otherOwner)) {
            mvc.perform(as(owner,csrf(post("/api/invitations"))).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\""+account.email().toUpperCase(Locale.ROOT)+"\"}"))
                .andExpect(status().isConflict());
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM invitations",Long.class)).isZero();
    }
    @Test void membershipIsCheckedAgainAtAcceptanceAndNeverTransfersExistingMember() throws Exception {
        String token=reinvite();
        jdbc.update("INSERT INTO memberships(user_id,cafe_id,role) VALUES (?,?,'MEMBER')",member.id(),otherCafe);
        mvc.perform(as(member,accept(token))).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT cafe_id FROM memberships WHERE user_id=?",Long.class,member.id())).isEqualTo(otherCafe);
        assertThat(jdbc.queryForObject("SELECT used_at FROM invitations",OffsetDateTime.class)).isNull();
        mvc.perform(as(member,get("/api/feedback"))).andExpect(status().isOk()).andExpect(jsonPath("$.cafeName").value("Cafe B"));
    }
    @Test void acceptRequiresLoginCsrfAndMatchingSessionEmailAndRejectsForgedUserId() throws Exception {
        String token=reinvite();
        mvc.perform(post("/api/invitations/accept").contentType(MediaType.APPLICATION_JSON).content("{\"token\":\""+token+"\"}"))
            .andExpect(status().isUnauthorized());
        mvc.perform(as(member,post("/api/invitations/accept")).contentType(MediaType.APPLICATION_JSON).content("{\"token\":\""+token+"\"}"))
            .andExpect(status().isForbidden());
        mvc.perform(as(otherOwner,accept(token))).andExpect(status().isBadRequest());
        mvc.perform(as(otherOwner,csrf(post("/api/invitations/accept"))).contentType(MediaType.APPLICATION_JSON)
            .content("{\"token\":\""+token+"\",\"userId\":"+member.id()+"}")).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT used_at FROM invitations",OffsetDateTime.class)).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM memberships WHERE user_id=?",Long.class,member.id())).isZero();
        mvc.perform(as(member,accept(token))).andExpect(status().isNoContent());
    }
    @Test void expiredAndInvalidRejoinLinksLeaveMembershipMissing() throws Exception {
        String token=reinvite();
        jdbc.update("UPDATE invitations SET created_at='2026-11-08T12:00:00Z',expires_at='2026-11-15T12:00:00Z'");
        mvc.perform(as(member,accept(token))).andExpect(status().isBadRequest());
        mvc.perform(as(member,accept("a".repeat(43)))).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM memberships WHERE user_id=?",Long.class,member.id())).isZero();
        assertThat(jdbc.queryForObject("SELECT used_at FROM invitations",OffsetDateTime.class)).isNull();
    }
    @Test void concurrentInvitationsCannotJoinTwoCafes() throws Exception {
        String first=reinvite();
        String second=token(invitations.create(otherOwner.id(),member.email()));
        ExecutorService pool=Executors.newFixedThreadPool(2);
        CountDownLatch start=new CountDownLatch(1);
        try {
            List<Future<Integer>> results=new ArrayList<>();
            for(String token:List.of(first,second)) results.add(pool.submit(()->{
                start.await();
                try { invitations.acceptExisting(token,member.id()); return 204; }
                catch(ResponseStatusException e) { return e.getStatusCode().value(); }
            }));
            start.countDown();
            assertThat(List.of(results.get(0).get(20,TimeUnit.SECONDS),results.get(1).get(20,TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder(204,409);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM memberships WHERE user_id=?",Long.class,member.id())).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM invitations WHERE used_at IS NOT NULL",Long.class)).isEqualTo(1);
        } finally { pool.shutdownNow(); }
    }
}
