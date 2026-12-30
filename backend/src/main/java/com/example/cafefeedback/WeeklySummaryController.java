package com.example.cafefeedback;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
public class WeeklySummaryController {
    private final WeeklySummaryService summaries;
    public WeeklySummaryController(WeeklySummaryService summaries) { this.summaries=summaries; }
    public record GenerateRequest(@NotBlank String date) {}
    public record RenameRequest(@NotBlank @Size(max=80) String title) {}
    @GetMapping("/api/reports/weekly/summary")
    public ResponseEntity<WeeklySummaryService.View> view(@AuthenticationPrincipal AccountPrincipal user,
            @RequestParam(name="date",required=false) String date) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(summaries.view(user.id(),date));
    }
    @PostMapping("/api/reports/weekly/summary")
    public ResponseEntity<WeeklySummaryService.View> generate(@AuthenticationPrincipal AccountPrincipal user,
            @Valid @RequestBody GenerateRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(summaries.generate(user.id(),request.date()));
    }
    @PatchMapping("/api/reports/weekly/themes/{id}")
    public ResponseEntity<Void> rename(@AuthenticationPrincipal AccountPrincipal user,@PathVariable long id,
            @Valid @RequestBody RenameRequest request) {
        summaries.rename(user.id(),id,request.title());return ResponseEntity.noContent().build();
    }
    @DeleteMapping("/api/reports/weekly/themes/{id}")
    public ResponseEntity<Void> remove(@AuthenticationPrincipal AccountPrincipal user,@PathVariable long id) {
        summaries.remove(user.id(),id);return ResponseEntity.noContent().build();
    }
}
