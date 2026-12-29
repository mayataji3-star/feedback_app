package com.example.cafefeedback;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import java.time.OffsetDateTime;
import java.util.*;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class WeeklyReportIntegrationTest extends PostgresIntegrationSupport {
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccountService accounts;
    @Autowired WeeklyReportService reports;
    @Autowired MockMvc mvc;
    UserAccount ownerA, memberA, ownerB;
    long cafeA, cafeB;
    static final String PASSWORD = "Example password 123!";

    @BeforeEach void clean() {
        jdbc.update("DELETE FROM invitations"); jdbc.update("DELETE FROM feedback");
        jdbc.update("DELETE FROM users"); jdbc.update("DELETE FROM cafes");
        ownerA = accounts.create("owner-a@x.com", PASSWORD, "Cafe A");
        ownerB = accounts.create("owner-b@x.com", PASSWORD, "Cafe B");
        cafeA = jdbc.queryForObject("SELECT cafe_id FROM memberships WHERE user_id=?", Long.class, ownerA.id());
        cafeB = jdbc.queryForObject("SELECT cafe_id FROM memberships WHERE user_id=?", Long.class, ownerB.id());
        memberA = accounts.createMember("member-a@x.com", PASSWORD, cafeA);
    }
    MockHttpServletRequestBuilder as(UserAccount account, MockHttpServletRequestBuilder request) {
        return request.with(user(new AccountPrincipal(account.id(), account.email(), "unused", account.createdAt())));
    }
    MockHttpServletRequestBuilder csrf(MockHttpServletRequestBuilder request) {
        return request.cookie(new Cookie("XSRF-TOKEN", "weekly-test-token")).header("X-XSRF-TOKEN", "weekly-test-token");
    }
    void insert(long cafe, String instant, String category, String source) {
        jdbc.update("""
            INSERT INTO feedback(cafe_id,request_id,comment,category,source,created_at)
            VALUES (?,?,'Report fixture',?,?,?)
            """, cafe, UUID.randomUUID(), category, source, OffsetDateTime.parse(instant));
    }
    long category(WeeklyReportService.Report report, String value) {
        return report.categories().stream().filter(row -> Objects.equals(row.value(),value)).findFirst().orElseThrow().count();
    }
    long source(WeeklyReportService.Report report, String value) {
        return report.sources().stream().filter(row -> Objects.equals(row.value(),value)).findFirst().orElseThrow().count();
    }
    @Test void weekUsesAmmanSundayMidnightThroughSaturdayIncludingItsLastMicrosecond() {
        insert(cafeA, "2026-11-14T20:59:59.999999Z", "SERVICE", "OTHER"); // Saturday, previous week
        insert(cafeA, "2026-11-14T21:00:00Z", "SERVICE", "GOOGLE_REVIEW"); // Sunday 00:00 Amman
        insert(cafeA, "2026-11-18T09:00:00Z", "SERVICE", "GOOGLE_REVIEW");
        insert(cafeA, "2026-11-21T20:59:59.999999Z", null, "WHATSAPP"); // Saturday's final microsecond
        insert(cafeA, "2026-11-21T21:00:00Z", "PRICING", "OTHER"); // Next Sunday
        var report = reports.report(ownerA.id(), "2026-11-18");
        assertThat(report.weekStart().toString()).isEqualTo("2026-11-15");
        assertThat(report.weekEnd().toString()).isEqualTo("2026-11-21");
        assertThat(report.timeZone()).isEqualTo("Asia/Amman");
        assertThat(report.totalComments()).isEqualTo(3);
        assertThat(category(report,"SERVICE")).isEqualTo(2);
        assertThat(category(report,null)).isEqualTo(1);
        assertThat(category(report,"PRICING")).isZero();
        assertThat(source(report,"GOOGLE_REVIEW")).isEqualTo(2);
        assertThat(source(report,"WHATSAPP")).isEqualTo(1);
        assertThat(source(report,"OTHER")).isZero();
        assertThat(reports.report(ownerA.id(),"2026-11-15")).isEqualTo(report);
        assertThat(reports.report(ownerA.id(),"2026-11-21")).isEqualTo(report);
    }
    @Test void bothRolesGetOnlyTheirCafeAndBrowserClaimsCannotChangeIt() throws Exception {
        insert(cafeA, "2026-11-18T09:00:00Z", "SERVICE", "IN_PERSON");
        insert(cafeA, "2026-11-19T09:00:00Z", "PRICING", "OTHER");
        insert(cafeB, "2026-11-18T09:00:00Z", "CLEANLINESS", "WHATSAPP");
        for (var account : List.of(ownerA, memberA)) {
            mvc.perform(as(account,get("/api/reports/weekly").param("date","2026-11-18")
                .param("cafeId",String.valueOf(cafeB)).param("userId",String.valueOf(ownerB.id()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.cafeName").value("Cafe A"))
                .andExpect(jsonPath("$.totalComments").value(2))
                .andExpect(header().string("Cache-Control","no-store"));
            var report = reports.report(account.id(),"2026-11-18");
            assertThat(category(report,"CLEANLINESS")).isZero();
            assertThat(source(report,"WHATSAPP")).isZero();
            assertThat(report.categories().stream().mapToLong(WeeklyReportService.Count::count).sum()).isEqualTo(2);
            assertThat(report.sources().stream().mapToLong(WeeklyReportService.Count::count).sum()).isEqualTo(2);
        }
        assertThat(reports.report(memberA.id(),"2026-11-18").role()).isEqualTo("MEMBER");
        var other = reports.report(ownerB.id(),"2026-11-18");
        assertThat(other.cafeName()).isEqualTo("Cafe B");
        assertThat(other.totalComments()).isEqualTo(1);
        assertThat(category(other,"SERVICE")).isZero();
    }
    @Test void emptyWeeksHaveZeroTotalsAndEveryFixedChoiceWithoutAnyAiDependency() throws Exception {
        mvc.perform(as(memberA,get("/api/reports/weekly").param("date","2026-10-01")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalComments").value(0))
            .andExpect(jsonPath("$.categories.length()").value(FeedbackCategory.values().length+1))
            .andExpect(jsonPath("$.sources.length()").value(FeedbackSource.values().length));
        var report = reports.report(memberA.id(),"2026-10-01");
        assertThat(report.categories()).allMatch(row -> row.count()==0);
        assertThat(report.sources()).allMatch(row -> row.count()==0);
        assertThat(report.categories()).anyMatch(row -> row.value()==null && row.label().equals("Uncategorized"));
    }
    @Test void invalidDatesAreRejectedAndOmittedDateUsesTheCurrentAmmanWeek() throws Exception {
        for (String date : List.of("", "bad", "2026-02-30", "2026-13-01", "0000-01-01", "+10000-01-01"))
            mvc.perform(as(memberA,get("/api/reports/weekly").param("date",date))).andExpect(status().isBadRequest());
        // The shared fixed clock is Sunday 15 November 2026.
        mvc.perform(as(memberA,get("/api/reports/weekly"))).andExpect(status().isOk())
            .andExpect(jsonPath("$.weekStart").value("2026-11-15")).andExpect(jsonPath("$.weekEnd").value("2026-11-21"));
    }
    @Test void anonymousIs401AndRemovalBlocksTheNextReportOnTheSameSession() throws Exception {
        mvc.perform(get("/api/reports/weekly")).andExpect(status().isUnauthorized());
        var login = mvc.perform(csrf(post("/api/auth/login")).param("email",memberA.email()).param("password",PASSWORD))
            .andExpect(status().isOk()).andReturn();
        var session = (MockHttpSession) login.getRequest().getSession(false);
        mvc.perform(get("/api/reports/weekly").session(session)).andExpect(status().isOk());
        mvc.perform(as(ownerA,csrf(delete("/api/team/"+memberA.id())))).andExpect(status().isNoContent());
        assertThat(session.isInvalid()).isFalse();
        mvc.perform(get("/api/reports/weekly").session(session)).andExpect(status().isForbidden());
    }
    @Test void recategorisingFeedbackUpdatesDatabaseCountsWithoutChangingTotal() {
        insert(cafeA,"2026-11-18T09:00:00Z",null,"OTHER");
        assertThat(category(reports.report(memberA.id(),"2026-11-18"),null)).isEqualTo(1);
        jdbc.update("UPDATE feedback SET category='SERVICE' WHERE cafe_id=?",cafeA);
        var report = reports.report(memberA.id(),"2026-11-18");
        assertThat(report.totalComments()).isEqualTo(1);
        assertThat(category(report,null)).isZero();
        assertThat(category(report,"SERVICE")).isEqualTo(1);
    }
    @Test void historicalDaylightSavingWeekUsesLocalBoundariesRatherThanFixed168Hours() {
        // Jordan advanced from UTC+2 to UTC+3 on Friday 26 March 2021.
        insert(cafeA,"2021-03-20T21:59:59.999999Z",null,"OTHER");
        insert(cafeA,"2021-03-20T22:00:00Z","SERVICE","OTHER");
        insert(cafeA,"2021-03-27T20:59:59.999999Z","SERVICE","OTHER");
        insert(cafeA,"2021-03-27T21:00:00Z",null,"OTHER");
        assertThat(reports.report(ownerA.id(),"2021-03-24").totalComments()).isEqualTo(2);
    }
}
