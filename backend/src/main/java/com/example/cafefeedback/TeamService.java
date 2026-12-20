package com.example.cafefeedback;

import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class TeamService {
    private final JdbcTemplate jdbc;
    private final MembershipService memberships;
    public TeamService(JdbcTemplate jdbc, MembershipService memberships) {
        this.jdbc=jdbc; this.memberships=memberships;
    }
    public record Member(long userId, String email, String role, OffsetDateTime joinedAt) {}
    public record Team(String cafeName, String role, long currentUserId, List<Member> members) {}

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Team list(long userId) {
        var membership=memberships.require(userId);
        String name=jdbc.queryForObject("SELECT name FROM cafes WHERE id=?",String.class,membership.cafeId());
        var members=jdbc.query("SELECT m.user_id,u.email,m.role,m.created_at FROM memberships m JOIN users u ON u.id=m.user_id WHERE m.cafe_id=? ORDER BY CASE m.role WHEN 'OWNER' THEN 0 ELSE 1 END,m.created_at,m.user_id",
            (row,n)->new Member(row.getLong("user_id"),row.getString("email"),row.getString("role"),row.getObject("created_at",OffsetDateTime.class)),membership.cafeId());
        return new Team(name,membership.role(),userId,members);
    }

    @Transactional
    public void remove(long ownerId, long targetUserId) {
        var membership=memberships.require(ownerId);
        requireOwner(membership);
        // Keep owner/removal operations for this cafe serialized.
        jdbc.queryForObject("SELECT id FROM cafes WHERE id=? FOR UPDATE",Long.class,membership.cafeId());
        var current=memberships.require(ownerId);
        requireOwner(current);
        if (current.cafeId()!=membership.cafeId()) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Your cafe membership changed. Refresh the page.");
        if (targetUserId==ownerId) throw new ResponseStatusException(HttpStatus.CONFLICT,"The owner cannot remove themselves.");
        int deleted=jdbc.update("DELETE FROM memberships WHERE cafe_id=? AND user_id=? AND role='MEMBER'",current.cafeId(),targetUserId);
        if (deleted!=1) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Team member was not found.");
        // Keep the account and feedback author references. Future requests recheck membership.
    }
    private void requireOwner(MembershipService.Membership membership) {
        if (!"OWNER".equals(membership.role())) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Only the cafe owner can remove staff.");
    }
}
