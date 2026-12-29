package com.example.cafefeedback;

import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class WeeklyReportService {
    static final ZoneId ZONE = ZoneId.of("Asia/Amman");
    private final JdbcTemplate jdbc;
    private final MembershipService memberships;
    private final Clock clock;

    public WeeklyReportService(JdbcTemplate jdbc, MembershipService memberships, Clock clock) {
        this.jdbc = jdbc;
        this.memberships = memberships;
        this.clock = clock;
    }
    public record Count(String value, String label, long count) {}
    public record Report(String cafeName, String role, LocalDate weekStart, LocalDate weekEnd,
                         String timeZone, long totalComments, List<Count> categories, List<Count> sources) {}
    private record Group(String category, String source, long count) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Report report(long userId, String date) {
        var membership = memberships.require(userId);
        LocalDate selected;
        try {
            selected = date == null ? LocalDate.now(clock.withZone(ZONE)) : LocalDate.parse(date);
            if (selected.getYear() < 1 || selected.getYear() > 9999) throw new DateTimeException("Unsupported year");
        } catch (DateTimeException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a valid date in YYYY-MM-DD format.");
        }
        LocalDate sunday = selected.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY));
        // Use local midnights, not a fixed UTC offset or a fixed number of hours.
        OffsetDateTime start = sunday.atStartOfDay(ZONE).toOffsetDateTime();
        OffsetDateTime end = sunday.plusWeeks(1).atStartOfDay(ZONE).toOffsetDateTime();
        String name = jdbc.queryForObject("SELECT name FROM cafes WHERE id=?", String.class, membership.cafeId());
        var groups = jdbc.query("""
            SELECT category, source, COUNT(*) AS comment_count
            FROM feedback
            WHERE cafe_id=? AND created_at>=? AND created_at<?
            GROUP BY category, source
            """, (row, number) -> new Group(row.getString("category"), row.getString("source"),
                row.getLong("comment_count")), membership.cafeId(), start, end);
        Map<String, Long> categories = new HashMap<>(), sources = new HashMap<>();
        long total = 0;
        for (var group : groups) {
            categories.merge(group.category(), group.count(), Long::sum);
            sources.merge(group.source(), group.count(), Long::sum);
            total += group.count();
        }
        List<Count> categoryCounts = new ArrayList<>();
        for (var category : FeedbackCategory.values())
            categoryCounts.add(new Count(category.name(), category.label(), categories.getOrDefault(category.name(), 0L)));
        categoryCounts.add(new Count(null, "Uncategorized", categories.getOrDefault(null, 0L)));
        List<Count> sourceCounts = new ArrayList<>();
        for (var source : FeedbackSource.values())
            sourceCounts.add(new Count(source.name(), source.label(), sources.getOrDefault(source.name(), 0L)));
        return new Report(name, membership.role(), sunday, sunday.plusDays(6), ZONE.getId(),
            total, categoryCounts, sourceCounts);
    }
}
