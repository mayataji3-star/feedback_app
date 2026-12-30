package com.example.cafefeedback;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class WeeklySummaryService {
    private final JdbcTemplate jdbc;
    private final MembershipService memberships;
    private final ThemeGenerator generator;
    private final Clock clock;
    private final TransactionTemplate read,write;
    public WeeklySummaryService(JdbcTemplate jdbc,MembershipService memberships,ThemeGenerator generator,
                                Clock clock,PlatformTransactionManager transactions) {
        this.jdbc=jdbc;this.memberships=memberships;this.generator=generator;this.clock=clock;
        read=new TransactionTemplate(transactions);read.setReadOnly(true);
        read.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        write=new TransactionTemplate(transactions);
        write.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }
    public record Theme(long id,String title,String explanation,boolean renamed,List<AiThemes.Comment> comments) {}
    public record Saved(long id,String summary,OffsetDateTime generatedAt,String model,boolean stale,List<Theme> themes) {}
    public record View(LocalDate weekStart,long commentCount,boolean enoughFeedback,Saved saved) {}
    private record Header(long id,String overall,OffsetDateTime generatedAt,String fingerprint,UUID revision) {}
    private record Snapshot(long cafeId,WeeklyWindow week,List<AiThemes.Comment> comments,UUID revision) {}

    public View view(long userId,String date) {
        return read.execute(status->{
            var membership=memberships.require(userId);
            var week=WeeklyWindow.at(date,clock);
            return view(membership.cafeId(),week,comments(membership.cafeId(),week));
        });
    }
    public View generate(long userId,String date) {
        Snapshot snapshot=read.execute(status->{
            var membership=owner(userId,false);
            var week=WeeklyWindow.at(date,clock);
            var comments=comments(membership.cafeId(),week);
            if(comments.size()<5) throw new ResponseStatusException(HttpStatus.CONFLICT,"There is not enough feedback yet. At least 5 comments are needed for an AI summary.");
            var old=header(membership.cafeId(),week);
            return new Snapshot(membership.cafeId(),week,comments,old==null?null:old.revision());
        });
        // Network calls run outside database transactions. Saved summaries remain readable on failure.
        var draft=AiThemes.validate(generator.generate(snapshot.comments()),
            snapshot.comments().stream().map(AiThemes.Comment::id).collect(Collectors.toSet()));
        return write.execute(status->{
            var membership=owner(userId,true);
            if(membership.cafeId()!=snapshot.cafeId()) throw changed();
            var currentComments=comments(membership.cafeId(),snapshot.week());
            if(!fingerprint(currentComments).equals(fingerprint(snapshot.comments()))) throw changed();
            var previous=header(membership.cafeId(),snapshot.week());
            if(!Objects.equals(snapshot.revision(),previous==null?null:previous.revision())) throw changed();
            // All citations must still exist in this cafe and week, not just in the provider output.
            Set<Long> currentIds=currentComments.stream().map(AiThemes.Comment::id).collect(Collectors.toSet());
            AiThemes.validate(draft,currentIds);
            long id;
            var now=OffsetDateTime.ofInstant(clock.instant(),ZoneOffset.UTC);
            String overall=String.join(" ",draft.summary());
            if(previous==null) {
                id=jdbc.queryForObject("""
                    INSERT INTO weekly_summaries(cafe_id,week_start,overall_summary,generated_by,generated_at,input_fingerprint,comment_count,revision)
                    VALUES (?,?,?,?,?,?,?,?) RETURNING id
                    """,Long.class,membership.cafeId(),snapshot.week().sunday(),overall,userId,now,
                    fingerprint(currentComments),currentComments.size(),UUID.randomUUID());
            } else {
                id=previous.id();
                jdbc.update("DELETE FROM summary_themes WHERE summary_id=?",id);
                jdbc.update("""
                    UPDATE weekly_summaries SET overall_summary=?,generated_by=?,generated_at=?,input_fingerprint=?,comment_count=?,revision=?
                    WHERE id=? AND cafe_id=?
                    """,overall,userId,now,fingerprint(currentComments),currentComments.size(),UUID.randomUUID(),id,membership.cafeId());
            }
            int position=0;
            for(var theme:draft.themes()) {
                long themeId=jdbc.queryForObject("INSERT INTO summary_themes(summary_id,position,title,explanation) VALUES (?,?,?,?) RETURNING id",
                    Long.class,id,position++,theme.title().strip(),theme.explanation().strip());
                for(long feedbackId:theme.commentIds()) jdbc.update("INSERT INTO theme_comments(theme_id,feedback_id) VALUES (?,?)",themeId,feedbackId);
            }
            return view(membership.cafeId(),snapshot.week(),currentComments);
        });
    }
    public void rename(long userId,long themeId,String title) {
        if(title==null || title.isBlank() || title.strip().length()>80)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Enter a theme title between 1 and 80 characters.");
        edit(userId,themeId,title.strip());
    }
    public void remove(long userId,long themeId) { edit(userId,themeId,null); }
    private void edit(long userId,long themeId,String title) {
        write.executeWithoutResult(status->{
            var membership=owner(userId,true);
            var summaries=jdbc.query("""
                SELECT s.id FROM weekly_summaries s JOIN summary_themes t ON t.summary_id=s.id
                WHERE t.id=? AND s.cafe_id=?
                """,(row,n)->row.getLong(1),themeId,membership.cafeId());
            if(summaries.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Theme was not found.");
            if(title==null) jdbc.update("DELETE FROM summary_themes WHERE id=? AND summary_id=?",themeId,summaries.getFirst());
            else jdbc.update("UPDATE summary_themes SET title=?,renamed=TRUE WHERE id=? AND summary_id=?",title,themeId,summaries.getFirst());
            jdbc.update("UPDATE weekly_summaries SET revision=? WHERE id=? AND cafe_id=?",UUID.randomUUID(),summaries.getFirst(),membership.cafeId());
        });
    }
    private MembershipService.Membership owner(long userId,boolean lock) {
        var membership=memberships.require(userId);
        if(!"OWNER".equals(membership.role())) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Only the cafe owner can change AI summaries.");
        if(lock) {
            jdbc.queryForObject("SELECT id FROM cafes WHERE id=? FOR UPDATE",Long.class,membership.cafeId());
            var current=memberships.require(userId);
            if(current.cafeId()!=membership.cafeId() || !"OWNER".equals(current.role())) throw changed();
        }
        return membership;
    }
    private List<AiThemes.Comment> comments(long cafeId,WeeklyWindow week) {
        return jdbc.query("SELECT id,comment,created_at,source FROM feedback WHERE cafe_id=? AND created_at>=? AND created_at<? ORDER BY id",
            (row,n)->new AiThemes.Comment(row.getLong("id"),row.getString("comment"),row.getObject("created_at",OffsetDateTime.class),row.getString("source")),
            cafeId,week.start(),week.end());
    }
    private Header header(long cafeId,WeeklyWindow week) {
        var rows=jdbc.query("SELECT id,overall_summary,generated_at,input_fingerprint,revision FROM weekly_summaries WHERE cafe_id=? AND week_start=?",
            (row,n)->new Header(row.getLong("id"),row.getString("overall_summary"),row.getObject("generated_at",OffsetDateTime.class),
                row.getString("input_fingerprint"),row.getObject("revision",UUID.class)),cafeId,week.sunday());
        return rows.isEmpty()?null:rows.getFirst();
    }
    private View view(long cafeId,WeeklyWindow week,List<AiThemes.Comment> comments) {
        var header=header(cafeId,week);
        Saved saved=null;
        if(header!=null) {
            Map<Long,AiThemes.Comment> evidence=comments.stream().collect(Collectors.toMap(AiThemes.Comment::id,c->c));
            var themes=jdbc.query("SELECT id,title,explanation,renamed FROM summary_themes WHERE summary_id=? ORDER BY position,id",
                (row,n)-> {
                    long id=row.getLong("id");
                    var support=jdbc.query("""
                        SELECT f.id FROM theme_comments tc JOIN feedback f ON f.id=tc.feedback_id
                        WHERE tc.theme_id=? AND f.cafe_id=? AND f.created_at>=? AND f.created_at<? ORDER BY f.id
                        """,(r,index)->r.getLong("id"),id,cafeId,week.start(),week.end()).stream().map(evidence::get).filter(Objects::nonNull).toList();
                    return new Theme(id,row.getString("title"),row.getString("explanation"),row.getBoolean("renamed"),support);
                },header.id());
            saved=new Saved(header.id(),header.overall(),header.generatedAt(),GroqClient.MODEL,
                !header.fingerprint().equals(fingerprint(comments)),themes);
        }
        return new View(week.sunday(),comments.size(),comments.size()>=5,saved);
    }
    private String fingerprint(List<AiThemes.Comment> comments) {
        try {
            var digest=MessageDigest.getInstance("SHA-256");
            for(var comment:comments) {
                byte[] text=comment.comment().getBytes(StandardCharsets.UTF_8);
                digest.update((comment.id()+":"+text.length+":").getBytes(StandardCharsets.UTF_8));digest.update(text);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch(NoSuchAlgorithmException exception) { throw new IllegalStateException(exception); }
    }
    private ResponseStatusException changed() {
        return new ResponseStatusException(HttpStatus.CONFLICT,"Feedback, membership or the saved summary changed during generation. Refresh and try again; the saved summary was kept.");
    }
}
