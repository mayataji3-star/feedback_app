package com.example.cafefeedback;

public enum FeedbackCategory {
    SERVICE("Service"),
    FOOD_AND_DRINKS("Food & Drinks"),
    PRICING("Pricing"),
    CLEANLINESS("Cleanliness"),
    OTHER("Other");

    private final String label;

    FeedbackCategory(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
