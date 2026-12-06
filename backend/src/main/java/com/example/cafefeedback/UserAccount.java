package com.example.cafefeedback;

import java.time.OffsetDateTime;

// The password hash is deliberately excluded from account details.
public record UserAccount(long id, String email, OffsetDateTime createdAt) {}
