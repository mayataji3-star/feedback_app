package com.example.cafefeedback;

import java.time.OffsetDateTime;

public record FeedbackEntry(
    long id,
    String comment,
    FeedbackSource source,
    FeedbackCategory category,
    OffsetDateTime createdAt,
    String authorEmail
) {}
