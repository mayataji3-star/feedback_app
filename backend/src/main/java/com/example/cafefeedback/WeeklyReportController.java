package com.example.cafefeedback;

import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
public class WeeklyReportController {
    private final WeeklyReportService reports;
    public WeeklyReportController(WeeklyReportService reports) { this.reports = reports; }

    @GetMapping("/api/reports/weekly")
    public ResponseEntity<WeeklyReportService.Report> report(@AuthenticationPrincipal AccountPrincipal user,
            @RequestParam(name="date", required=false) String date) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(reports.report(user.id(), date));
    }
}
