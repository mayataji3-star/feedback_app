package com.example.cafefeedback;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

public record MonthlyWindow(OffsetDateTime start, OffsetDateTime end) {
    public static final ZoneId ZONE = ZoneId.of("Asia/Amman");

    public static MonthlyWindow at(Clock clock) {
        ZonedDateTime now = clock.instant().atZone(ZONE);
        ZonedDateTime start = now.toLocalDate().withDayOfMonth(1).atStartOfDay(ZONE);
        return new MonthlyWindow(start.toOffsetDateTime(), start.plusMonths(1).toOffsetDateTime());
    }
}
