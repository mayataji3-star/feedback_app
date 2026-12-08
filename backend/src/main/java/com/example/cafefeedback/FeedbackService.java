package com.example.cafefeedback;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class FeedbackService {
    public static final int MONTHLY_LIMIT = 50;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public FeedbackService(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public record Board(
        String cafeName,
        List<FeedbackEntry> entries,
        long usedThisMonth,
        int monthlyLimit,
        OffsetDateTime resetsAt,
        String timeZone
    ) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Board board() {
        long cafeId = demoCafeId(false);
        String cafeName = jdbc.queryForObject("SELECT name FROM cafes WHERE id = ?", String.class, cafeId);
        MonthlyWindow window = MonthlyWindow.at(clock);
        List<FeedbackEntry> entries = jdbc.query(
            "SELECT f.*, u.email AS author_email FROM feedback f LEFT JOIN users u ON u.id = f.created_by "
            + "WHERE f.cafe_id = ? ORDER BY f.created_at DESC, f.id DESC",
            this::mapEntry, cafeId
        );
        return new Board(cafeName, entries, used(cafeId, window), MONTHLY_LIMIT,
            window.end(), MonthlyWindow.ZONE.getId());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public FeedbackEntry save(FeedbackRequest request, long createdBy) {
        // Serialize submissions for this café so simultaneous saves cannot exceed the cap.
        long cafeId = demoCafeId(true);
        List<FeedbackEntry> previous = jdbc.query(
            "SELECT f.*, u.email AS author_email FROM feedback f LEFT JOIN users u ON u.id = f.created_by "
            + "WHERE f.cafe_id = ? AND f.request_id = ?",
            this::mapEntry, cafeId, request.requestId()
        );
        String comment = request.comment().strip();
        if (!previous.isEmpty()) {
            FeedbackEntry entry = previous.getFirst();
            if (!entry.comment().equals(comment) || entry.source() != request.source()
                || entry.category() != request.category()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This request ID was already used for different feedback.");
            }
            return entry;
        }
        OffsetDateTime savedAt = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        MonthlyWindow window = MonthlyWindow.at(Clock.fixed(savedAt.toInstant(), ZoneOffset.UTC));
        if (used(cafeId, window) >= MONTHLY_LIMIT) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "This café has reached its 50-entry monthly limit. New entries reopen on "
                + window.end().toLocalDate() + " at midnight in Asia/Amman. Saved feedback is still available.");
        }
        return jdbc.queryForObject("""
            WITH saved AS (
                INSERT INTO feedback (cafe_id, request_id, comment, source, category, created_at, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING *
            )
            SELECT saved.*, u.email AS author_email FROM saved LEFT JOIN users u ON u.id = saved.created_by
            """, this::mapEntry, cafeId, request.requestId(), comment, request.source().name(),
            request.category() == null ? null : request.category().name(),
            savedAt, createdBy);
    }

    @Transactional(readOnly = true)
    public FeedbackEntry get(long id) {
        long cafeId = demoCafeId(false);
        List<FeedbackEntry> entries = jdbc.query(
            "SELECT f.*, u.email AS author_email FROM feedback f LEFT JOIN users u ON u.id = f.created_by "
            + "WHERE f.cafe_id = ? AND f.id = ?", this::mapEntry, cafeId, id);
        if (entries.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Feedback was not found.");
        }
        return entries.getFirst();
    }

    private long demoCafeId(boolean lock) {
        String sql = "SELECT id FROM cafes WHERE is_demo = TRUE";
        if (lock) {
            sql += " FOR UPDATE";
        }
        List<Long> ids = jdbc.queryForList(sql, Long.class);
        if (ids.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "The sample café is unavailable. Check the backend migration logs.");
        }
        return ids.getFirst();
    }

    private long used(long cafeId, MonthlyWindow window) {
        Long count = jdbc.queryForObject("""
            SELECT COUNT(*) FROM feedback
            WHERE cafe_id = ? AND created_at >= ? AND created_at < ?
            """, Long.class, cafeId, window.start(), window.end());
        return count == null ? 0 : count;
    }

    private FeedbackEntry mapEntry(ResultSet row, int rowNumber) throws SQLException {
        String category = row.getString("category");
        return new FeedbackEntry(row.getLong("id"), row.getString("comment"),
            FeedbackSource.valueOf(row.getString("source")),
            category == null ? null : FeedbackCategory.valueOf(category),
            row.getObject("created_at", OffsetDateTime.class), row.getString("author_email"));
    }
}
