package com.example.cafefeedback;

import java.util.*;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class ThemeGenerator {
    private final GroqClient groq;
    public ThemeGenerator(GroqClient groq) { this.groq=groq; }
    public AiThemes.Draft generate(List<AiThemes.Comment> comments) {
        // Only IDs and text from one cafe/week enter the provider request; no account emails or credentials.
        var evidence=comments.stream().map(c->Map.of("id",Long.toString(c.id()),"comment",c.comment())).toList();
        var batches=partition("comments",evidence);
        if(batches.size()>64) throw GroqClient.unavailable("There is too much feedback to summarize in one run. The weekly counts are still available.");
        long deadline=System.nanoTime()+120_000_000_000L;
        List<AiThemes.Draft> drafts=new ArrayList<>();
        for(var batch:batches) {
            time(deadline);
            Set<Long> ids=batch.stream().map(row->Long.parseLong((String)row.get("id"))).collect(Collectors.toSet());
            drafts.add(groq.complete("comments",batch,ids));
        }
        while(drafts.size()>1) {
            var candidates=drafts.stream().map(this::candidate).toList();
            var groups=partition("merge",candidates);
            if(groups.size()>=drafts.size()) throw GroqClient.unavailable("The AI drafts are too large to combine safely. Please try again later.");
            List<AiThemes.Draft> merged=new ArrayList<>();
            for(var group:groups) {
                time(deadline);
                Set<Long> ids=new HashSet<>();
                for(var candidate:group) {
                    @SuppressWarnings("unchecked") var themes=(List<Map<String,Object>>)candidate.get("themes");
                    for(var theme:themes) {
                        @SuppressWarnings("unchecked") var support=(List<String>)theme.get("commentIds");
                        support.forEach(id->ids.add(Long.parseLong(id)));
                    }
                }
                merged.add(groq.complete("merge",group,ids));
            }
            drafts=merged;
        }
        return AiThemes.validate(drafts.getFirst(),comments.stream().map(AiThemes.Comment::id).collect(Collectors.toSet()));
    }
    private Map<String,Object> candidate(AiThemes.Draft draft) {
        return Map.of("summary",draft.summary(),"themes",draft.themes().stream().map(t->Map.<String,Object>of(
            "title",t.title(),"explanation",t.explanation(),"commentIds",t.commentIds().stream().map(Object::toString).toList())).toList());
    }
    private List<List<Map<String,?>>> partition(String kind,List<? extends Map<String,?>> items) {
        List<List<Map<String,?>>> result=new ArrayList<>();List<Map<String,?>> batch=new ArrayList<>();
        for(var item:items) {
            batch.add(item);
            if(!groq.fits(kind,batch)) {
                batch.removeLast();
                if(batch.isEmpty()) throw GroqClient.unavailable("A comment is too large for the AI request budget. The weekly report is still available.");
                result.add(List.copyOf(batch));batch=new ArrayList<>();batch.add(item);
                if(!groq.fits(kind,batch)) throw GroqClient.unavailable("AI input exceeds the request budget. The weekly report is still available.");
            }
        }
        if(!batch.isEmpty()) result.add(List.copyOf(batch));
        return result;
    }
    private void time(long deadline) {
        if(System.nanoTime()>deadline) throw GroqClient.unavailable("AI generation took too long. The previous saved summary has been kept.");
    }
}
