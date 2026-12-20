package com.example.cafefeedback;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Locale;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserAccountService {
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;
    private final Validator validator;

    public UserAccountService(JdbcTemplate jdbc, PasswordEncoder passwordEncoder,
                              Clock clock, Validator validator) {
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
        this.validator = validator;
    }

    private record CafeInput(@NotBlank @Size(max = 120) String name) {}

    private record EmailInput(@NotBlank @Email @Size(max = 254) String email) {}

    public static class EmailAlreadyRegisteredException extends RuntimeException {
        public EmailAlreadyRegisteredException() {
            super("An account with this email already exists.");
        }
    }

    public static class InvalidPasswordException extends IllegalArgumentException {
        public InvalidPasswordException() {
            super("Use at least 12 characters and no more than 72 UTF-8 bytes for your password.");
        }
    }

    @Transactional
    public UserAccount create(String email, String rawPassword, String cafeName) {
        String name = cafeName == null ? null : cafeName.strip();
        var cafeViolations = validator.validate(new CafeInput(name));
        if (!cafeViolations.isEmpty()) throw new ConstraintViolationException(cafeViolations);
        UserAccount account = createAccount(email, rawPassword);
        long cafeId = jdbc.queryForObject("INSERT INTO cafes(name) VALUES (?) RETURNING id", Long.class, name);
        jdbc.update("INSERT INTO memberships(user_id,cafe_id,role) VALUES (?,?,'OWNER')", account.id(), cafeId);
        return account;
    }

    @Transactional
    public UserAccount createMember(String email, String rawPassword, long cafeId) {
        UserAccount account = createAccount(email, rawPassword);
        jdbc.update("INSERT INTO memberships(user_id,cafe_id,role) VALUES (?,?,'MEMBER')", account.id(), cafeId);
        return account;
    }

    private UserAccount createAccount(String email, String rawPassword) {
        String normalizedEmail = email == null ? null : email.strip().toLowerCase(Locale.ROOT);
        var violations = validator.validate(new EmailInput(normalizedEmail));
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
        // BCrypt accepts at most 72 UTF-8 bytes. Do not trim or silently truncate passwords.
        if (rawPassword == null || rawPassword.codePointCount(0, rawPassword.length()) < 12
            || rawPassword.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new InvalidPasswordException();
        }
        String hash = passwordEncoder.encode(rawPassword);
        UserAccount account;
        try {
            account = jdbc.queryForObject("""
                INSERT INTO users (email, password_hash, created_at)
                VALUES (?, ?, ?) RETURNING id, email, created_at
                """, (row, number) -> new UserAccount(row.getLong("id"), row.getString("email"),
                    row.getObject("created_at", OffsetDateTime.class)),
                normalizedEmail, hash, OffsetDateTime.now(clock));
        } catch (DuplicateKeyException exception) {
            // The database enforces uniqueness even when two requests arrive together.
            // Do not expose SQL parameters or password hashes through an account error.
            throw new EmailAlreadyRegisteredException();
        }
        return account;
    }
}
