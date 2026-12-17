package com.example.cafefeedback;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;

class FeedbackServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-29T10:00:00Z"), ZoneOffset.UTC);
    private final MembershipService memberships = mock(MembershipService.class);
    private final FeedbackService service = new FeedbackService(jdbc, clock, memberships);
    private final UUID requestId = UUID.randomUUID();

    @Test
    void rejectsEntry51AfterLockingTheCafe() {
        when(memberships.require(1L)).thenReturn(new MembershipService.Membership(1L, "OWNER"));
        when(jdbc.queryForObject(contains("COUNT(*)"), eq(Long.class), eq(1L), any(), any()))
            .thenReturn(50L);
        assertThatThrownBy(() -> service.save(
            new FeedbackRequest("Hello", FeedbackSource.OTHER, null, requestId), 1L))
            .isInstanceOf(ResponseStatusException.class).hasMessageContaining("50-entry");
        verify(jdbc, never()).queryForObject(contains("INSERT INTO feedback"),
            org.mockito.ArgumentMatchers.<RowMapper<FeedbackEntry>>any(), any(Object[].class));
    }

    @Test
    void anUnchangedRetryReturnsTheOriginalEntryWithoutUsingAnotherSlot() {
        when(memberships.require(1L)).thenReturn(new MembershipService.Membership(1L, "OWNER"));
        FeedbackEntry saved = new FeedbackEntry(2, "Hello", FeedbackSource.OTHER, null,
            OffsetDateTime.parse("2026-11-29T10:00:00Z"), "fixture@x.com");
        when(jdbc.query(contains("request_id"),
            org.mockito.ArgumentMatchers.<RowMapper<FeedbackEntry>>any(), eq(1L), eq(requestId)))
            .thenReturn(List.of(saved));
        assertThat(service.save(new FeedbackRequest("Hello", FeedbackSource.OTHER, null, requestId), 1L))
            .isEqualTo(saved);
        verify(jdbc, never()).queryForObject(contains("COUNT(*)"), eq(Long.class), any(), any(), any());
    }
}
