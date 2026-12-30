package com.example.cafefeedback;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import java.util.*;
import java.time.*;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.server.ResponseStatusException;

class WeeklySummaryIntegrationTest extends PostgresIntegrationSupport {
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccountService accounts;
    @Autowired FeedbackService feedback;
    @Autowired WeeklySummaryService summaries;
    @Autowired MockMvc mvc;
    @MockitoBean ThemeGenerator generator;
    UserAccount owner,member,other;
    long cafe;
    static final String DATE="2026-11-15", PASSWORD="Example password 123!";
    @BeforeEach void clean() {
        jdbc.update("DELETE FROM invitations");jdbc.update("DELETE FROM feedback");jdbc.update("DELETE FROM users");jdbc.update("DELETE FROM cafes");
        owner=accounts.create("owner@x.com",PASSWORD,"Cafe A");
        cafe=jdbc.queryForObject("SELECT cafe_id FROM memberships WHERE user_id=?",Long.class,owner.id());
        member=accounts.createMember("member@x.com",PASSWORD,cafe);
        other=accounts.create("other@x.com",PASSWORD,"Cafe B");
        when(generator.generate(anyList())).thenAnswer(invocation->{
            List<AiThemes.Comment> input=invocation.getArgument(0);
            return draft(input.getFirst().id());
        });
    }
    AiThemes.Draft draft(long id) { return new AiThemes.Draft(List.of("Service is a recurring topic.","Read the supporting comments for details."),
        List.of(new AiThemes.ThemeDraft("Service","Customers comment on the service.",List.of(id)))); }
    long add(UserAccount account,String text) {
        return feedback.save(new FeedbackRequest(text,FeedbackSource.OTHER,null,UUID.randomUUID()),account.id()).id();
    }
    void five(UserAccount account) { for(int i=0;i<5;i++) add(account,"Original comment "+i+" from "+account.id()); }
    MockHttpServletRequestBuilder as(UserAccount account,MockHttpServletRequestBuilder request) {
        return request.with(user(new AccountPrincipal(account.id(),account.email(),"unused",account.createdAt())));
    }
    MockHttpServletRequestBuilder csrf(MockHttpServletRequestBuilder request) {
        return request.cookie(new Cookie("XSRF-TOKEN","summary-test-token")).header("X-XSRF-TOKEN","summary-test-token");
    }
    MockHttpServletRequestBuilder generate() {
        return csrf(post("/api/reports/weekly/summary")).contentType(MediaType.APPLICATION_JSON).content("{\"date\":\""+DATE+"\"}");
    }
    @Test void fewerThanFiveNeverCallsAiAndDoesNotSaveAnything() throws Exception {
        for(int i=0;i<4;i++) add(owner,"Too few "+i);
        mvc.perform(as(owner,generate())).andExpect(status().isConflict());
        mvc.perform(as(member,get("/api/reports/weekly/summary").param("date",DATE))).andExpect(status().isOk())
            .andExpect(jsonPath("$.enoughFeedback").value(false)).andExpect(jsonPath("$.saved").isEmpty());
        verifyNoInteractions(generator);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM weekly_summaries",Long.class)).isZero();
    }
    @Test void ownerGeneratesSavedThemesAndMemberSeesOriginalDatabaseComments() throws Exception {
        five(owner);five(other);
        mvc.perform(as(owner,generate())).andExpect(status().isOk()).andExpect(jsonPath("$.saved.themes.length()").value(1))
            .andExpect(jsonPath("$.saved.model").value("openai/gpt-oss-20b"));
        var view=summaries.view(member.id(),DATE);
        assertThat(view.saved().themes().getFirst().comments().getFirst().comment()).isEqualTo("Original comment 0 from "+owner.id());
        assertThat(view.saved().summary()).isEqualTo("Service is a recurring topic. Read the supporting comments for details.");
        assertThat(summaries.view(other.id(),DATE).saved()).isNull();
        verify(generator).generate(argThat(comments->comments.size()==5 && comments.stream().noneMatch(c->c.comment().contains("from "+other.id()))));
        mvc.perform(as(member,get("/api/reports/weekly/summary").param("date",DATE).param("cafeId","999")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.saved.stale").value(false));
    }
    @Test void memberCannotGenerateRegenerateRenameOrRemoveEvenWithValidCsrf() throws Exception {
        five(owner);var saved=summaries.generate(owner.id(),DATE).saved();long theme=saved.themes().getFirst().id();
        clearInvocations(generator);
        mvc.perform(as(member,generate())).andExpect(status().isForbidden());
        mvc.perform(as(member,csrf(patch("/api/reports/weekly/themes/"+theme))).contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Changed\"}"))
            .andExpect(status().isForbidden());
        mvc.perform(as(member,csrf(delete("/api/reports/weekly/themes/"+theme)))).andExpect(status().isForbidden());
        verifyNoInteractions(generator);
        assertThat(summaries.view(owner.id(),DATE).saved().themes().getFirst().title()).isEqualTo("Service");
    }
    @Test void ownerCanRenameAndRemoveWithoutChangingFeedbackOrOverallSummary() throws Exception {
        five(owner);var saved=summaries.generate(owner.id(),DATE).saved();long theme=saved.themes().getFirst().id();
        mvc.perform(as(owner,csrf(patch("/api/reports/weekly/themes/"+theme))).contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Better title\"}"))
            .andExpect(status().isNoContent());
        var renamed=summaries.view(member.id(),DATE).saved().themes().getFirst();
        assertThat(renamed.title()).isEqualTo("Better title");assertThat(renamed.renamed()).isTrue();
        mvc.perform(as(owner,csrf(delete("/api/reports/weekly/themes/"+theme)))).andExpect(status().isNoContent());
        assertThat(summaries.view(member.id(),DATE).saved().themes()).isEmpty();
        assertThat(summaries.view(member.id(),DATE).saved().summary()).isEqualTo(saved.summary());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM feedback WHERE cafe_id=?",Long.class,cafe)).isEqualTo(5);
    }
    @Test void anotherCafeCannotReadOrEditThemesById() throws Exception {
        five(owner);long theme=summaries.generate(owner.id(),DATE).saved().themes().getFirst().id();
        mvc.perform(as(other,csrf(patch("/api/reports/weekly/themes/"+theme))).contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Foreign\"}"))
            .andExpect(status().isNotFound());
        mvc.perform(as(other,csrf(delete("/api/reports/weekly/themes/"+theme)))).andExpect(status().isNotFound());
        mvc.perform(as(other,get("/api/reports/weekly/summary").param("date",DATE).param("cafeId",String.valueOf(cafe))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.saved").isEmpty());
    }
    @Test void inventedForeignAndWrongWeekCitationsAreRejectedWithoutSaving() throws Exception {
        five(owner);long foreign=add(other,"Private other cafe");
        long old=jdbc.queryForObject("INSERT INTO feedback(cafe_id,request_id,comment,source,created_at) VALUES (?,?,?,'OTHER','2026-10-01T00:00:00Z') RETURNING id",
            Long.class,cafe,UUID.randomUUID(),"Different week");
        for(long bad:List.of(foreign,old,Long.MAX_VALUE)) {
            when(generator.generate(anyList())).thenReturn(draft(bad));
            mvc.perform(as(owner,generate())).andExpect(status().isBadGateway());
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM weekly_summaries",Long.class)).isZero();
    }
    @Test void failedRegenerationKeepsSavedSummaryAndCountsAvailable() throws Exception {
        five(owner);var before=summaries.generate(owner.id(),DATE).saved();
        when(generator.generate(anyList())).thenThrow(GroqClient.unavailable("Groq is busy. Please try again later."));
        mvc.perform(as(owner,generate())).andExpect(status().isServiceUnavailable());
        assertThat(summaries.view(member.id(),DATE).saved()).isEqualTo(before);
        mvc.perform(as(member,get("/api/reports/weekly"))).andExpect(status().isOk()).andExpect(jsonPath("$.totalComments").value(5));
    }
    @Test void successfulRegenerationReplacesOldThemesAndEdits() {
        five(owner);var old=summaries.generate(owner.id(),DATE).saved();long oldTheme=old.themes().getFirst().id();
        summaries.rename(owner.id(),oldTheme,"Manual correction");
        var regenerated=summaries.generate(owner.id(),DATE).saved();
        assertThat(regenerated.id()).isEqualTo(old.id());assertThat(regenerated.themes().getFirst().id()).isNotEqualTo(oldTheme);
        assertThat(regenerated.themes().getFirst().renamed()).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM weekly_summaries",Long.class)).isEqualTo(1);
    }
    @Test void changesDuringGenerationDoNotOverwriteExistingSavedData() {
        five(owner);var old=summaries.generate(owner.id(),DATE).saved();
        when(generator.generate(anyList())).thenAnswer(invocation->{
            summaries.rename(owner.id(),old.themes().getFirst().id(),"Keep my edit");return draft(old.themes().getFirst().comments().getFirst().id());
        });
        assertThatThrownBy(()->summaries.generate(owner.id(),DATE)).isInstanceOfSatisfying(ResponseStatusException.class,e->assertThat(e.getStatusCode().value()).isEqualTo(409));
        assertThat(summaries.view(member.id(),DATE).saved().themes().getFirst().title()).isEqualTo("Keep my edit");
    }
    @Test void feedbackAddedDuringGenerationRejectsStaleResultAndShowsSavedSummaryAsOutdated() {
        five(owner);var old=summaries.generate(owner.id(),DATE).saved();
        when(generator.generate(anyList())).thenAnswer(invocation->{add(owner,"New comment during generation");return draft(old.themes().getFirst().comments().getFirst().id());});
        assertThatThrownBy(()->summaries.generate(owner.id(),DATE)).isInstanceOfSatisfying(ResponseStatusException.class,e->assertThat(e.getStatusCode().value()).isEqualTo(409));
        var view=summaries.view(member.id(),DATE);assertThat(view.commentCount()).isEqualTo(6);
        assertThat(view.saved().stale()).isTrue();assertThat(view.saved().summary()).isEqualTo(old.summary());
    }
    @Test void loginCsrfAndRemovedMemberRulesApplyToSummaryEndpoints() throws Exception {
        mvc.perform(get("/api/reports/weekly/summary")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/reports/weekly/summary")).andExpect(status().isUnauthorized());
        mvc.perform(as(owner,post("/api/reports/weekly/summary")).contentType(MediaType.APPLICATION_JSON).content("{\"date\":\""+DATE+"\"}"))
            .andExpect(status().isForbidden());
        var result=mvc.perform(csrf(post("/api/auth/login")).param("email",member.email()).param("password",PASSWORD)).andExpect(status().isOk()).andReturn();
        var session=(MockHttpSession)result.getRequest().getSession(false);
        mvc.perform(as(owner,csrf(delete("/api/team/"+member.id())))).andExpect(status().isNoContent());
        mvc.perform(get("/api/reports/weekly/summary").session(session)).andExpect(status().isForbidden());
    }
    @Test void invalidDatesAndBrowserCafeClaimsAreRejectedBeforeAiCall() throws Exception {
        mvc.perform(as(owner,get("/api/reports/weekly/summary").param("date","bad"))).andExpect(status().isBadRequest());
        mvc.perform(as(owner,csrf(post("/api/reports/weekly/summary"))).contentType(MediaType.APPLICATION_JSON).content("{\"date\":\""+DATE+"\",\"cafeId\":99}"))
            .andExpect(status().isBadRequest());
        verifyNoInteractions(generator);
    }
}
