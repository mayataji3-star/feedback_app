package com.example.cafefeedback;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import jakarta.servlet.http.Cookie;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.server.ResponseStatusException;

class InvitationIntegrationTest extends PostgresIntegrationSupport {
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccountService accounts;
    @Autowired InvitationService invitations;
    @Autowired FeedbackService feedback;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    static final String PASSWORD="Example password 123!";
    UserAccount owner;
    long cafe;
    @BeforeEach void clean() {
        jdbc.update("DELETE FROM invitations"); jdbc.update("DELETE FROM feedback");
        jdbc.update("DELETE FROM users"); jdbc.update("DELETE FROM cafes");
        owner=accounts.create("owner@x.com",PASSWORD,"Owner Cafe");
        cafe=jdbc.queryForObject("SELECT cafe_id FROM memberships WHERE user_id=?",Long.class,owner.id());
    }
    MockHttpServletRequestBuilder csrf(MockHttpServletRequestBuilder request) {
        return request.cookie(new Cookie("XSRF-TOKEN","invitation-test-token"))
            .header("X-XSRF-TOKEN","invitation-test-token");
    }
    MockHttpServletRequestBuilder as(UserAccount account,MockHttpServletRequestBuilder request) {
        return request.with(user(new AccountPrincipal(account.id(),account.email(),"unused",account.createdAt())));
    }
    String token(InvitationService.Created invite) { return invite.invitePath().split("#invite=",2)[1]; }
    ResultActions signup(String token,String email,String password) throws Exception {
        return mvc.perform(csrf(post("/api/auth/signup")).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email",email,"password",password,"invitationToken",token))));
    }
    @Test void ownerGetsRandomLinkAndDatabaseStoresOnlyHashWithSevenDayExpiry() throws Exception {
        var response=mvc.perform(as(owner,csrf(post("/api/invitations"))).param("cafeId","999")
            .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"STAFF@X.COM\"}"))
            .andExpect(status().isCreated()).andExpect(header().string("Cache-Control","no-store")).andReturn();
        String path=json.readTree(response.getResponse().getContentAsString()).get("invitePath").asText();
        assertThat(path).matches("/signup#invite=[A-Za-z0-9_-]{43}");
        String raw=path.split("#invite=",2)[1];
        String hash=jdbc.queryForObject("SELECT token_hash FROM invitations",String.class);
        assertThat(hash).isEqualTo(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)))).isNotEqualTo(raw);
        assertThat(jdbc.queryForObject("SELECT cafe_id FROM invitations",Long.class)).isEqualTo(cafe);
        assertThat(jdbc.queryForObject("SELECT email FROM invitations",String.class)).isEqualTo("staff@x.com");
        assertThat(jdbc.queryForObject("SELECT expires_at-created_at=interval '168 hours' FROM invitations",Boolean.class)).isTrue();
        Set<String> tokens=new HashSet<>();tokens.add(raw);
        for(int i=0;i<12;i++) assertThat(tokens.add(token(invitations.create(owner.id(),"person"+i+"@x.com")))).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_schema='public' AND table_name='invitations' AND column_name IN ('token','raw_token')",Long.class)).isZero();
    }
    @Test void memberCannotInviteAndBrowserCannotChooseTheCafe() throws Exception {
        var member=accounts.createMember("member@x.com",PASSWORD,cafe);
        mvc.perform(as(member,csrf(post("/api/invitations"))).contentType(MediaType.APPLICATION_JSON)
            .content("{\"email\":\"staff@x.com\"}")).andExpect(status().isForbidden());
        mvc.perform(as(owner,csrf(post("/api/invitations"))).contentType(MediaType.APPLICATION_JSON)
            .content("{\"email\":\"staff@x.com\",\"cafeId\":999}")).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM invitations",Long.class)).isZero();
    }
    @Test void protectedInviteCreationRequiresLoginAndCsrf() throws Exception {
        mvc.perform(post("/api/invitations").contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"a@x.com\"}"))
            .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/membership")).andExpect(status().isUnauthorized());
        mvc.perform(as(owner,post("/api/invitations")).contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"a@x.com\"}"))
            .andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/invitation").contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"invalid\"}"))
            .andExpect(status().isForbidden());
    }
    @Test void previewWorksWithoutLoginAndRevealsOnlyInvitationDetails() throws Exception {
        String token=token(invitations.create(owner.id(),"staff@x.com"));
        mvc.perform(csrf(post("/api/auth/invitation")).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("token",token))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.cafeName").value("Owner Cafe"))
            .andExpect(jsonPath("$.email").value("staff@x.com"))
            .andExpect(jsonPath("$.tokenHash").doesNotExist()).andExpect(header().string("Cache-Control","no-store"));
    }
    @Test void invitedSignupCreatesMemberWithoutCreatingAnotherCafe() throws Exception {
        String token=token(invitations.create(owner.id(),"staff@x.com"));
        var response=signup(token,"STAFF@X.COM",PASSWORD).andExpect(status().isCreated()).andReturn();
        long id=json.readTree(response.getResponse().getContentAsString()).get("id").asLong();
        assertThat(jdbc.queryForObject("SELECT cafe_id FROM memberships WHERE user_id=?",Long.class,id)).isEqualTo(cafe);
        assertThat(jdbc.queryForObject("SELECT role FROM memberships WHERE user_id=?",String.class,id)).isEqualTo("MEMBER");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cafes",Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT used_at IS NOT NULL FROM invitations",Boolean.class)).isTrue();
        assertThat(feedback.board(id).cafeName()).isEqualTo("Owner Cafe");
        var member=new UserAccount(id,"staff@x.com",owner.createdAt());
        mvc.perform(as(member,get("/api/membership"))).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("MEMBER"));
    }
    @Test void differentEmailIsRejectedWithoutConsumingInvitation() throws Exception {
        String token=token(invitations.create(owner.id(),"staff@x.com"));
        signup(token,"wrong@x.com",PASSWORD).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users",Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT used_at FROM invitations",OffsetDateTime.class)).isNull();
        signup(token,"staff@x.com",PASSWORD).andExpect(status().isCreated());
    }
    @Test void expiredInvitationAndExactExpiryAreRejected() throws Exception {
        String token=token(invitations.create(owner.id(),"staff@x.com"));
        jdbc.update("UPDATE invitations SET created_at='2026-11-07T12:00:00Z',expires_at='2026-11-14T12:00:00Z'");
        signup(token,"staff@x.com",PASSWORD).andExpect(status().isBadRequest());
        jdbc.update("UPDATE invitations SET created_at='2026-11-08T12:00:00Z',expires_at='2026-11-15T12:00:00Z'");
        signup(token,"staff@x.com",PASSWORD).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users",Long.class)).isEqualTo(1);
    }
    @Test void usedInvitationCannotBeReplayedOrPreviewed() throws Exception {
        String token=token(invitations.create(owner.id(),"staff@x.com"));
        signup(token,"staff@x.com",PASSWORD).andExpect(status().isCreated());
        signup(token,"staff@x.com",PASSWORD).andExpect(status().isBadRequest());
        assertThatThrownBy(()->invitations.preview(token)).isInstanceOf(ResponseStatusException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users",Long.class)).isEqualTo(2);
    }
    @Test void unknownMalformedAndEmptyTokensDoNotFallBackToOwnerSignup() throws Exception {
        for(String token:List.of("", "bad", "a".repeat(43), "a".repeat(129)))
            signup(token,"staff@x.com",PASSWORD).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users",Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cafes",Long.class)).isEqualTo(1);
    }
    @Test void failedAccountCreationLeavesInvitationUnused() throws Exception {
        String token=token(invitations.create(owner.id(),"staff@x.com"));
        signup(token,"staff@x.com","short").andExpect(status().isBadRequest());
        jdbc.execute("ALTER TABLE memberships ADD CONSTRAINT test_reject_member CHECK(role<>'MEMBER') NOT VALID");
        try {
            assertThatThrownBy(()->invitations.accept(token,"staff@x.com",PASSWORD))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM users",Long.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT used_at FROM invitations",OffsetDateTime.class)).isNull();
        } finally { jdbc.execute("ALTER TABLE memberships DROP CONSTRAINT test_reject_member"); }
        signup(token,"staff@x.com",PASSWORD).andExpect(status().isCreated());
    }
    @Test void twoConcurrentAcceptancesProduceExactlyOneMember() throws Exception {
        String token=token(invitations.create(owner.id(),"staff@x.com"));
        ExecutorService pool=Executors.newFixedThreadPool(2);
        CountDownLatch start=new CountDownLatch(1);
        try {
            List<Future<Integer>> results=new ArrayList<>();
            for(int i=0;i<2;i++) results.add(pool.submit(()->{
                start.await();
                try { invitations.accept(token,"staff@x.com",PASSWORD); return 201; }
                catch(ResponseStatusException e) { return e.getStatusCode().value(); }
            }));
            start.countDown();
            assertThat(List.of(results.get(0).get(20,TimeUnit.SECONDS),results.get(1).get(20,TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder(201,400);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM users",Long.class)).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM memberships WHERE role='MEMBER'",Long.class)).isEqualTo(1);
        } finally { pool.shutdownNow(); }
    }
    @Test void registeredEmailsCannotJoinASecondCafe() throws Exception {
        accounts.create("registered@x.com",PASSWORD,"Other Cafe");
        assertThatThrownBy(()->invitations.create(owner.id(),"REGISTERED@X.COM")).isInstanceOfSatisfying(ResponseStatusException.class,
            e->assertThat(e.getStatusCode().value()).isEqualTo(409));
        String token=token(invitations.create(owner.id(),"future@x.com"));
        accounts.create("future@x.com",PASSWORD,"Future Cafe");
        signup(token,"future@x.com",PASSWORD).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT used_at FROM invitations",OffsetDateTime.class)).isNull();
    }
    @Test void ownershipIsReadAgainRatherThanTrustedFromLogin() throws Exception {
        String token=token(invitations.create(owner.id(),"staff@x.com"));
        jdbc.update("UPDATE memberships SET role='MEMBER' WHERE user_id=?",owner.id());
        mvc.perform(as(owner,csrf(post("/api/invitations"))).contentType(MediaType.APPLICATION_JSON)
            .content("{\"email\":\"new@x.com\"}")).andExpect(status().isForbidden());
        signup(token,"staff@x.com",PASSWORD).andExpect(status().isBadRequest());
    }
}
