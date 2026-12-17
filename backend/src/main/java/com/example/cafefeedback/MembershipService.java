package com.example.cafefeedback;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class MembershipService {
    private final JdbcTemplate jdbc;
    public MembershipService(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public record Membership(long cafeId, String role) {}

    // Query current membership on every request; do not cache it in the login session.
    public Membership require(long userId) {
        var rows = jdbc.query("SELECT cafe_id, role FROM memberships WHERE user_id = ?",
            (row, n) -> new Membership(row.getLong("cafe_id"), row.getString("role")), userId);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.FORBIDDEN,
            "You no longer have access to a cafe.");
        return rows.getFirst();
    }
}
