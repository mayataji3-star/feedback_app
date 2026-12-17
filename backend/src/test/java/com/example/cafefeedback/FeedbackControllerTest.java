package com.example.cafefeedback;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

@WebMvcTest(FeedbackController.class)
class FeedbackControllerTest {
    @Autowired MockMvc mvc;
    @MockitoBean FeedbackService service;
    @MockitoBean MembershipService memberships;

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder postFeedback() {
        var principal = new AccountPrincipal(1, "fixture@x.com", "unused", OffsetDateTime.parse("2026-11-15T12:00:00Z"));
        return post("/api/feedback").with(user(principal)).with(csrf());
    }

    private static final String ID = "d0652e52-f827-4f6b-aa53-d4b621bf4586";

    @Test
    void acceptsAllowedValuesAndAnOptionalCategory() throws Exception {
        when(service.save(any(), anyLong())).thenReturn(new FeedbackEntry(1, "Friendly staff",
            FeedbackSource.IN_PERSON, null, OffsetDateTime.parse("2026-11-29T10:00:00Z"), "fixture@x.com"));
        mvc.perform(postFeedback().contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"comment":"Friendly staff","source":"IN_PERSON","category":null,"requestId":"%s"}
                """.formatted(ID)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.comment").value("Friendly staff"));
    }

    @Test
    void rejectsBlankCommentsBeforeCallingTheService() throws Exception {
        mvc.perform(postFeedback().contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"comment":"   ","source":"IN_PERSON","requestId":"%s"}
                """.formatted(ID)))
            .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void rejectsFreeTextSourcesAndCategories() throws Exception {
        for (String body : new String[] {
            """
            {"comment":"Hello","source":"email","requestId":"%s"}
            """.formatted(ID),
            """
            {"comment":"Hello","source":"OTHER","category":"anything","requestId":"%s"}
            """.formatted(ID)
        }) {
            mvc.perform(postFeedback().contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(service);
    }

    @Test
    void rejectsOversizedCommentsAndMissingSources() throws Exception {
        for (String body : new String[] {
            """
            {"comment":"%s","source":"OTHER","requestId":"%s"}
            """.formatted("x".repeat(2001), ID),
            """
            {"comment":"Hello","requestId":"%s"}
            """.formatted(ID)
        }) {
            mvc.perform(postFeedback().contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(service);
    }

    @Test
    void rejectsAttemptsToChooseACafeThroughTheRequestBody() throws Exception {
        mvc.perform(postFeedback().contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"comment":"Hello","source":"OTHER","cafeId":999,"requestId":"%s"}
                """.formatted(ID)))
            .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void returnsTheMonthlyLimitMessage() throws Exception {
        when(service.save(any(), anyLong())).thenThrow(new ResponseStatusException(
            HttpStatus.CONFLICT, "Monthly limit reached."));
        mvc.perform(postFeedback().contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"comment":"Hello","source":"OTHER","requestId":"%s"}
                """.formatted(ID)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("Monthly limit reached."));
    }
}
