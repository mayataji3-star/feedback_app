package com.example.cafefeedback;

import static org.assertj.core.api.Assertions.assertThat;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class MonthlyWindowTest {
    @Test
    void monthResetsAtJordanMidnightEvenWhenUtcIsStillThePreviousDay() {
        MonthlyWindow before = MonthlyWindow.at(Clock.fixed(
            Instant.parse("2026-11-30T20:59:59Z"), ZoneOffset.UTC));
        MonthlyWindow after = MonthlyWindow.at(Clock.fixed(
            Instant.parse("2026-11-30T21:00:00Z"), ZoneOffset.UTC));
        assertThat(before.start().toLocalDate().toString()).isEqualTo("2026-11-01");
        assertThat(after.start().toInstant()).isEqualTo(Instant.parse("2026-11-30T21:00:00Z"));
        assertThat(after.end().toInstant()).isEqualTo(Instant.parse("2026-12-31T21:00:00Z"));
    }
}
