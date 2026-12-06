package com.example.cafefeedback;

import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;

// User erases password credentials after authentication; this object stays on the server.
public class AccountPrincipal extends User {
    private final long id;
    private final OffsetDateTime createdAt;

    public AccountPrincipal(long id, String email, String hash, OffsetDateTime createdAt) {
        super(email, hash, List.of(new SimpleGrantedAuthority("ROLE_USER")));
        this.id = id;
        this.createdAt = createdAt;
    }

    public long id() { return id; }
    public UserAccount account() { return new UserAccount(id, getUsername(), createdAt); }
}
