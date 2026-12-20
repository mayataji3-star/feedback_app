package com.example.cafefeedback;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import java.util.*;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class TeamRolesIntegrationTest extends PostgresIntegrationSupport {
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccountService accounts;
    @Autowired FeedbackService feedback;
    @Autowired MockMvc mvc;
    UserAccount owner,member,otherOwner,otherMember;
    long cafe,otherCafe;
    static final String PASSWORD="Example password 123!";
    @BeforeEach void clean() {
        jdbc.update("DELETE FROM invitations"); jdbc.update("DELETE FROM feedback");
        jdbc.update("DELETE FROM users"); jdbc.update("DELETE FROM cafes");
        owner=accounts.create("owner@x.com",PASSWORD,"Cafe A");
        cafe=jdbc.queryForObject("SELECT cafe_id FROM memberships WHERE user_id=?",Long.class,owner.id());
        member=accounts.createMember("member@x.com",PASSWORD,cafe);
        otherOwner=accounts.create("other-owner@x.com",PASSWORD,"Cafe B");
        otherCafe=jdbc.queryForObject("SELECT cafe_id FROM memberships WHERE user_id=?",Long.class,otherOwner.id());
        otherMember=accounts.createMember("other-member@x.com",PASSWORD,otherCafe);
    }
    MockHttpServletRequestBuilder csrf(MockHttpServletRequestBuilder request) {
        return request.cookie(new Cookie("XSRF-TOKEN","roles-test-token")).header("X-XSRF-TOKEN","roles-test-token");
    }
    MockHttpServletRequestBuilder as(UserAccount account,MockHttpServletRequestBuilder request) {
        return request.with(user(new AccountPrincipal(account.id(),account.email(),"unused",account.createdAt())));
    }
    String payload() { return "{\"comment\":\"Team feedback\",\"source\":\"OTHER\",\"requestId\":\""+UUID.randomUUID()+"\"}"; }
    @Test void ownersAndMembersCanSeeOnlyTheirOwnTeam() throws Exception {
        for(var account:List.of(owner,member)) {
            String response=mvc.perform(as(account,get("/api/team").param("cafeId",String.valueOf(otherCafe))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.members.length()").value(2))
                .andExpect(jsonPath("$.cafeName").value("Cafe A")).andReturn().getResponse().getContentAsString();
            assertThat(response).contains(owner.email(),member.email()).doesNotContain(otherOwner.email(),otherMember.email(),"password","token_hash");
        }
    }
    @Test void ownerCanRemoveMemberWithoutDeletingAccountOrAuthoredFeedback() throws Exception {
        var entry=feedback.save(new FeedbackRequest("Written by staff",FeedbackSource.OTHER,null,UUID.randomUUID()),member.id());
        mvc.perform(as(owner,csrf(delete("/api/team/"+member.id())))).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM memberships WHERE user_id=?",Long.class,member.id())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE id=?",Long.class,member.id())).isEqualTo(1);
        assertThat(feedback.get(entry.id(),owner.id()).authorEmail()).isEqualTo(member.email());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM memberships WHERE cafe_id=? AND role='OWNER'",Long.class,cafe)).isEqualTo(1);
    }
    @Test void memberCannotRemoveSelfOwnerOrAnotherMemberOrInvite() throws Exception {
        for(long id:List.of(member.id(),owner.id(),otherMember.id()))
            mvc.perform(as(member,csrf(delete("/api/team/"+id)))).andExpect(status().isForbidden());
        mvc.perform(as(member,csrf(post("/api/invitations"))).contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"new@x.com\"}"))
            .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM memberships",Long.class)).isEqualTo(4);
    }
    @Test void ownerCannotRemoveThemselvesAndOwnerIsRetained() throws Exception {
        mvc.perform(as(owner,csrf(delete("/api/team/"+owner.id())))).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT role FROM memberships WHERE user_id=?",String.class,owner.id())).isEqualTo("OWNER");
    }
    @Test void ownerCannotRemoveOrDiscoverAnotherCafesMember() throws Exception {
        mvc.perform(as(owner,csrf(delete("/api/team/"+otherMember.id())))).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT cafe_id FROM memberships WHERE user_id=?",Long.class,otherMember.id())).isEqualTo(otherCafe);
    }
    @Test void removalBlocksEveryCafeEndpointOnTheSameExistingSession() throws Exception {
        var login=mvc.perform(csrf(post("/api/auth/login")).param("email",member.email()).param("password",PASSWORD))
            .andExpect(status().isOk()).andReturn();
        var session=(MockHttpSession)login.getRequest().getSession(false);
        var entry=feedback.save(new FeedbackRequest("Old staff feedback",FeedbackSource.OTHER,null,UUID.randomUUID()),member.id());
        mvc.perform(get("/api/team").session(session)).andExpect(status().isOk());
        mvc.perform(as(owner,csrf(delete("/api/team/"+member.id())))).andExpect(status().isNoContent());
        assertThat(session.isInvalid()).isFalse();
        for(String path:List.of("/api/team","/api/feedback","/api/feedback/"+entry.id(),"/api/options","/api/membership"))
            mvc.perform(get(path).session(session)).andExpect(status().isForbidden());
        mvc.perform(csrf(post("/api/feedback")).session(session).contentType(MediaType.APPLICATION_JSON).content(payload())).andExpect(status().isForbidden());
        mvc.perform(csrf(patch("/api/feedback/"+entry.id()+"/category")).session(session).contentType(MediaType.APPLICATION_JSON).content("{\"category\":\"SERVICE\"}"))
            .andExpect(status().isForbidden());
        mvc.perform(csrf(post("/api/invitations")).session(session).contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"new@x.com\"}"))
            .andExpect(status().isForbidden());
        mvc.perform(csrf(delete("/api/team/"+owner.id())).session(session)).andExpect(status().isForbidden());
    }
    @Test void anonymousRequestsReturn401AndLoggedInWritesRequireCsrf() throws Exception {
        mvc.perform(get("/api/team")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/team/"+member.id())).andExpect(status().isUnauthorized());
        var entry=feedback.save(new FeedbackRequest("Hello",FeedbackSource.OTHER,null,UUID.randomUUID()),owner.id());
        mvc.perform(patch("/api/feedback/"+entry.id()+"/category").contentType(MediaType.APPLICATION_JSON).content("{\"category\":\"SERVICE\"}"))
            .andExpect(status().isUnauthorized());
        mvc.perform(as(owner,delete("/api/team/"+member.id()))).andExpect(status().isForbidden());
        mvc.perform(as(member,patch("/api/feedback/"+entry.id()+"/category")).contentType(MediaType.APPLICATION_JSON).content("{\"category\":\"SERVICE\"}"))
            .andExpect(status().isForbidden());
    }
    @Test void bothRolesCanAddViewAndCategoriseFeedbackWithoutChangingItsAuthorOrUsage() throws Exception {
        for(var account:List.of(owner,member)) {
            mvc.perform(as(account,csrf(post("/api/feedback"))).contentType(MediaType.APPLICATION_JSON).content(payload()))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.authorEmail").value(account.email()));
        }
        long entry=jdbc.queryForObject("SELECT min(id) FROM feedback",Long.class);
        long author=jdbc.queryForObject("SELECT created_by FROM feedback WHERE id=?",Long.class,entry);
        for(var account:List.of(owner,member)) {
            mvc.perform(as(account,get("/api/feedback"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value(account.id()==owner.id()?"OWNER":"MEMBER"));
            mvc.perform(as(account,csrf(patch("/api/feedback/"+entry+"/category"))).contentType(MediaType.APPLICATION_JSON).content("{\"category\":\"SERVICE\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.category").value("SERVICE"));
        }
        mvc.perform(as(member,csrf(patch("/api/feedback/"+entry+"/category"))).contentType(MediaType.APPLICATION_JSON).content("{\"category\":null}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.category").isEmpty());
        assertThat(jdbc.queryForObject("SELECT created_by FROM feedback WHERE id=?",Long.class,entry)).isEqualTo(author);
        assertThat(feedback.board(owner.id()).usedThisMonth()).isEqualTo(2);
    }
    @Test void categoryUpdatesAreScopedToCafeAndRejectInvalidValues() throws Exception {
        var other=feedback.save(new FeedbackRequest("Other cafe",FeedbackSource.OTHER,null,UUID.randomUUID()),otherOwner.id());
        mvc.perform(as(owner,csrf(patch("/api/feedback/"+other.id()+"/category"))).contentType(MediaType.APPLICATION_JSON).content("{\"category\":\"SERVICE\"}"))
            .andExpect(status().isNotFound());
        var own=feedback.save(new FeedbackRequest("Our cafe",FeedbackSource.OTHER,null,UUID.randomUUID()),member.id());
        for(String body:List.of("{\"category\":\"UNLISTED\"}","{\"category\":\"SERVICE\",\"cafeId\":999}","not json"))
            mvc.perform(as(member,csrf(patch("/api/feedback/"+own.id()+"/category"))).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        assertThat(feedback.get(own.id(),owner.id()).category()).isNull();
        assertThat(feedback.get(other.id(),otherOwner.id()).category()).isNull();
    }
}
