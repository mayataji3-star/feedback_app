package com.example.cafefeedback;

public enum FeedbackSource {
    GOOGLE_REVIEW("Google Review"),
    WHATSAPP("WhatsApp"),
    IN_PERSON("In Person"),
    OTHER("Other");

    private final String label;

    FeedbackSource(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
