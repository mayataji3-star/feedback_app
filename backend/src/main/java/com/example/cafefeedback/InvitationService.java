package com.example.cafefeedback;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.*;
import java.util.*;
import jakarta.validation.*;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class InvitationService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final JdbcTemplate jdbc;
    private final MembershipService memberships;
    private final UserAccountService accounts;
    private final Clock clock;
    private final Validator validator;
    public InvitationService(JdbcTemplate jdbc, MembershipService memberships, UserAccountService accounts,
                             Clock clock, Validator validator) {
        this.jdbc=jdbc; this.memberships=memberships; this.accounts=accounts; this.clock=clock; this.validator=validator;
    }
    private record EmailInput(@NotBlank @Email @Size(max=254) String email) {}
    public record Created(String invitePath, String cafeName, String email, OffsetDateTime expiresAt) {
        @Override public String toString() { return "Created[invitation link redacted]"; }
    }
    public record Preview(String cafeName, String email, OffsetDateTime expiresAt, boolean existingAccount) {}
    private record Invitation(long id, long cafeId, String cafeName, String email,
                              OffsetDateTime expiresAt, OffsetDateTime usedAt, long invitedBy) {}
    private OffsetDateTime now() { return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC); }
    private ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "This invitation is invalid, expired or already used.");
    }
    private static String hash(String token) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException exception) { throw new IllegalStateException("SHA-256 is unavailable", exception); }
    }
    @Transactional
    public Created create(long ownerId, String email) {
        var membership=memberships.require(ownerId);
        if (!"OWNER".equals(membership.role())) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the cafe owner can invite staff.");
        String normalized=email==null?null:email.strip().toLowerCase(Locale.ROOT);
        var violations=validator.validate(new EmailInput(normalized));
        if (!violations.isEmpty()) throw new ConstraintViolationException(violations);
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM users u JOIN memberships m ON m.user_id=u.id WHERE lower(u.email)=?)",Boolean.class,normalized)))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"That account already belongs to a cafe. It cannot join another cafe.");
        byte[] bytes=new byte[32]; RANDOM.nextBytes(bytes);
        String token=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        OffsetDateTime created=now(), expires=created.plusDays(7);
        jdbc.update("INSERT INTO invitations(cafe_id,email,token_hash,invited_by,created_at,expires_at) VALUES (?,?,?,?,?,?)",
            membership.cafeId(),normalized,hash(token),ownerId,created,expires);
        String name=jdbc.queryForObject("SELECT name FROM cafes WHERE id=?",String.class,membership.cafeId());
        // URL fragment stays out of server access logs. The browser builds the absolute URL.
        return new Created("/signup#invite="+token,name,normalized,expires);
    }
    private Invitation find(String token, boolean lock) {
        if (token==null || !token.matches("[A-Za-z0-9_-]{43}")) throw invalid();
        var rows=jdbc.query("SELECT i.*,c.name AS cafe_name FROM invitations i JOIN cafes c ON c.id=i.cafe_id WHERE i.token_hash=?"
            +(lock?" FOR UPDATE OF i":""), (row,n)->new Invitation(row.getLong("id"),row.getLong("cafe_id"),
                row.getString("cafe_name"),row.getString("email"),row.getObject("expires_at",OffsetDateTime.class),
                row.getObject("used_at",OffsetDateTime.class),row.getLong("invited_by")),hash(token));
        if (rows.isEmpty()) throw invalid();
        var invitation=rows.getFirst();
        if (invitation.usedAt()!=null || !invitation.expiresAt().isAfter(now())) throw invalid();
        if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM memberships WHERE user_id=? AND cafe_id=? AND role='OWNER')",
            Boolean.class,invitation.invitedBy(),invitation.cafeId()))) throw invalid();
        return invitation;
    }
    @Transactional(readOnly=true)
    public Preview preview(String token) {
        var invitation=find(token,false);
        boolean existing=Boolean.TRUE.equals(jdbc.queryForObject(
            "SELECT EXISTS(SELECT 1 FROM users WHERE lower(email)=?)",Boolean.class,invitation.email()));
        return new Preview(invitation.cafeName(),invitation.email(),invitation.expiresAt(),existing);
    }
    @Transactional
    public UserAccount accept(String token, String email, String password) {
        // Row lock plus one transaction ensures two requests cannot consume the same link.
        var invitation=find(token,true);
        if (email==null || !invitation.email().equals(email.strip().toLowerCase(Locale.ROOT)))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Use the invited email address.");
        UserAccount account=accounts.createMember(email,password,invitation.cafeId());
        consume(invitation);
        return account;
    }
    @Transactional
    public void acceptExisting(String token, long userId) {
        var invitation=find(token,true);
        // Lock the account as well: different invite links must not add this user to two cafes.
        String email=jdbc.queryForObject("SELECT email FROM users WHERE id=? FOR UPDATE",String.class,userId);
        if (!invitation.email().equalsIgnoreCase(email))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Log in with the invited email address.");
        if (Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM memberships WHERE user_id=?)",Boolean.class,userId)))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"You already belong to a cafe. This invitation cannot be accepted.");
        jdbc.update("INSERT INTO memberships(user_id,cafe_id,role) VALUES (?,?,'MEMBER')",userId,invitation.cafeId());
        consume(invitation);
    }
    private void consume(Invitation invitation) {
        OffsetDateTime accepted=now();
        int updated=jdbc.update("UPDATE invitations SET used_at=? WHERE id=? AND used_at IS NULL AND expires_at>?",
            accepted,invitation.id(),accepted);
        if (updated!=1) throw invalid(); // Also rolls back account/membership if expiry passed during hashing.
    }
}
