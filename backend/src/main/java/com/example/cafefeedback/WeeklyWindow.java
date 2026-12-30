package com.example.cafefeedback;

import java.time.*;
import java.time.temporal.TemporalAdjusters;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public record WeeklyWindow(LocalDate sunday) {
    public static final ZoneId ZONE = ZoneId.of("Asia/Amman");
    public static WeeklyWindow at(String date, Clock clock) {
        try {
            LocalDate selected = date == null ? LocalDate.now(clock.withZone(ZONE)) : LocalDate.parse(date);
            if (selected.getYear() < 1 || selected.getYear() > 9999) throw new DateTimeException("Unsupported year");
            return new WeeklyWindow(selected.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY)));
        } catch (DateTimeException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a valid date in YYYY-MM-DD format.");
        }
    }
    public OffsetDateTime start() { return sunday.atStartOfDay(ZONE).toOffsetDateTime(); }
    public OffsetDateTime end() { return sunday.plusWeeks(1).atStartOfDay(ZONE).toOffsetDateTime(); }
}
