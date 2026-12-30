package com.example.cafefeedback;

import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public final class AiThemes {
    private AiThemes() {}
    public record Comment(long id, String comment, OffsetDateTime createdAt, String source) {}
    public record ThemeDraft(String title, String explanation, List<Long> commentIds) {}
    public record Draft(List<String> summary, List<ThemeDraft> themes) {}
    static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY,
            "The AI returned an invalid summary. The previous saved summary has been kept. Please try again.");
    }
    static Draft validate(Draft draft, Set<Long> allowed) {
        if (draft == null || draft.summary() == null || draft.summary().size()<2 || draft.summary().size()>3
            || draft.themes()==null || draft.themes().size()>5) throw invalid();
        for (String sentence : draft.summary()) text(sentence,240);
        for (var theme : draft.themes()) {
            if (theme==null) throw invalid();
            text(theme.title(),80); text(theme.explanation(),320);
            var ids=theme.commentIds();
            if (ids==null || ids.isEmpty() || ids.size()>10 || new HashSet<>(ids).size()!=ids.size()
                || !allowed.containsAll(ids)) throw invalid();
        }
        return draft;
    }
    static void text(String text, int maximum) {
        if (text==null || text.isBlank() || text.length()>maximum) throw invalid();
    }
}
