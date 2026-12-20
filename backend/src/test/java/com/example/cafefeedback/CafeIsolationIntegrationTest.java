package com.example.cafefeedback;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import java.util.UUID;
import jakarta.servlet.http.Cookie;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class CafeIsolationIntegrationTest extends PostgresIntegrationSupport {
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccountService accounts;
    @Autowired FeedbackService feedback;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    UserAccount ownerA,memberA,ownerB;
    long cafeA,cafeB;
    static final String PASSWORD="Example password 123!";
    @BeforeEach void clean() {
        jdbc.update("DELETE FROM invitations"); jdbc.update("DELETE FROM feedback");
        jdbc.update("DELETE FROM users"); jdbc.update("DELETE FROM cafes");
        ownerA=accounts.create("owner-a@x.com",PASSWORD,"Cafe A");
        ownerB=accounts.create("owner-b@x.com",PASSWORD,"Cafe B");
        cafeA=jdbc.queryForObject("SELECT cafe_id FROM memberships WHERE user_id=?",Long.class,ownerA.id());
        cafeB=jdbc.queryForObject("SELECT cafe_id FROM memberships WHERE user_id=?",Long.class,ownerB.id());
        memberA=accounts.createMember("member-a@x.com",PASSWORD,cafeA);
    }
    MockHttpServletRequestBuilder as(UserAccount account,MockHttpServletRequestBuilder request) {
        return request.with(user(new AccountPrincipal(account.id(),account.email(),"unused",account.createdAt())));
    }
    MockHttpServletRequestBuilder writeAs(UserAccount account,MockHttpServletRequestBuilder request) {
        return as(account,request).cookie(new Cookie("XSRF-TOKEN","isolation-test-token"))
            .header("X-XSRF-TOKEN","isolation-test-token").contentType(MediaType.APPLICATION_JSON);
    }
    String body(UUID requestId) {
        return "{\"comment\":\"Same request text\",\"source\":\"OTHER\",\"requestId\":\""+requestId+"\"}";
    }
    @Test void listingAndLookupIgnoreBrowserCafeClaimsAndHideForeignIds() throws Exception {
        var our=feedback.save(new FeedbackRequest("Visible in A",FeedbackSource.OTHER,null,UUID.randomUUID()),ownerA.id());
        var theirs=feedback.save(new FeedbackRequest("Private in B",FeedbackSource.OTHER,null,UUID.randomUUID()),ownerB.id());
        String result=mvc.perform(as(memberA,get("/api/feedback").param("cafeId",String.valueOf(cafeB)).param("cafe_id",String.valueOf(cafeB))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.cafeName").value("Cafe A"))
            .andExpect(jsonPath("$.entries.length()").value(1)).andExpect(jsonPath("$.entries[0].id").value(our.id()))
            .andReturn().getResponse().getContentAsString();
        assertThat(result).doesNotContain("Private in B",ownerB.email());
        String foreign=mvc.perform(as(memberA,get("/api/feedback/"+theirs.id()))).andExpect(status().isNotFound())
            .andReturn().getResponse().getContentAsString();
        String missing=mvc.perform(as(memberA,get("/api/feedback/9223372036854775807"))).andExpect(status().isNotFound())
            .andReturn().getResponse().getContentAsString();
        assertThat(foreign).isEqualTo(missing);
    }
    @Test void saveRejectsCafeInJsonAndCannotBeRedirectedByQueryParameters() throws Exception {
        String body=body(UUID.randomUUID());
        String forged=body.replace("{","{\"cafeId\":"+cafeB+",");
        mvc.perform(writeAs(memberA,post("/api/feedback")).content(forged)).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM feedback",Long.class)).isZero();
        var result=mvc.perform(writeAs(memberA,post("/api/feedback").param("cafeId",String.valueOf(cafeB)).param("cafe_id",String.valueOf(cafeB)))
            .content(body)).andExpect(status().isCreated()).andExpect(jsonPath("$.authorEmail").value(memberA.email())).andReturn();
        long id=json.readTree(result.getResponse().getContentAsString()).get("id").asLong();
        assertThat(jdbc.queryForObject("SELECT cafe_id FROM feedback WHERE id=?",Long.class,id)).isEqualTo(cafeA);
        assertThat(jdbc.queryForObject("SELECT created_by FROM feedback WHERE id=?",Long.class,id)).isEqualTo(memberA.id());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM feedback WHERE cafe_id=?",Long.class,cafeB)).isZero();
        mvc.perform(as(ownerB,get("/api/feedback/"+id))).andExpect(status().isNotFound());
    }
    @Test void sameRequestIdAndItsRetriesRemainSeparateBetweenCafes() throws Exception {
        String body=body(UUID.randomUUID());
        var responseA=mvc.perform(writeAs(memberA,post("/api/feedback")).content(body)).andExpect(status().isCreated())
            .andExpect(jsonPath("$.authorEmail").value(memberA.email())).andReturn();
        var responseB=mvc.perform(writeAs(ownerB,post("/api/feedback")).content(body)).andExpect(status().isCreated())
            .andExpect(jsonPath("$.authorEmail").value(ownerB.email())).andReturn();
        long idA=json.readTree(responseA.getResponse().getContentAsString()).get("id").asLong();
        long idB=json.readTree(responseB.getResponse().getContentAsString()).get("id").asLong();
        assertThat(idA).isNotEqualTo(idB);
        mvc.perform(writeAs(memberA,post("/api/feedback")).content(body)).andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(idA));
        mvc.perform(writeAs(ownerB,post("/api/feedback")).content(body)).andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(idB));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM feedback WHERE cafe_id=?",Long.class,cafeA)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM feedback WHERE cafe_id=?",Long.class,cafeB)).isEqualTo(1);
    }
}
