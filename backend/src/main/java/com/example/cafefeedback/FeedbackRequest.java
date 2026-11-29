package com.example.cafefeedback;

import java.util.UUID;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record FeedbackRequest(
    @NotBlank(message = "Write a feedback comment.")
    @Size(max = 2000, message = "Keep the comment to 2,000 characters or fewer.")
    String comment,
    @NotNull(message = "Choose a feedback source.") FeedbackSource source,
    FeedbackCategory category,
    @NotNull(message = "A request ID is required.") UUID requestId
) {}
