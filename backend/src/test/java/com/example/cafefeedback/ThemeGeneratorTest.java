package com.example.cafefeedback;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class ThemeGeneratorTest {
    List<AiThemes.Comment> comments(int count) {
        List<AiThemes.Comment> comments=new ArrayList<>();
        for(int i=1;i<=count;i++) comments.add(new AiThemes.Comment(i,"Original "+i,OffsetDateTime.parse("2026-11-15T12:00:00Z"),"OTHER"));
        return comments;
    }
    AiThemes.Draft draft(Set<Long> ids) {
        return new AiThemes.Draft(List.of("Several comments discuss service.","Check their original wording."),
            List.of(new AiThemes.ThemeDraft("Service","Service is discussed.",List.of(ids.stream().min(Long::compareTo).orElseThrow()))));
    }
    @Test void splitsBusyWeekWithoutDroppingCommentsAndMergesIntoAtMostFiveThemes() {
        GroqClient client=mock(GroqClient.class);
        when(client.fits(anyString(),any())).thenAnswer(i->((List<?>)i.getArgument(1)).size()<=2);
        Set<Long> sent=new HashSet<>();
        when(client.complete(anyString(),any(),anySet())).thenAnswer(i->{
            Set<Long> ids=i.getArgument(2);
            if(i.getArgument(0).equals("comments")) sent.addAll(ids);
            return draft(ids);
        });
        var result=new ThemeGenerator(client).generate(comments(9));
        assertThat(sent).containsExactlyInAnyOrder(1L,2L,3L,4L,5L,6L,7L,8L,9L);
        assertThat(result.themes()).hasSizeLessThanOrEqualTo(5);
        verify(client,atLeastOnce()).complete(eq("merge"),any(),anySet());
    }
    @Test void impossibleRequestBudgetFailsBeforeCallingProvider() {
        GroqClient client=mock(GroqClient.class);when(client.fits(anyString(),any())).thenReturn(false);
        assertThatThrownBy(()->new ThemeGenerator(client).generate(comments(5))).isInstanceOf(ResponseStatusException.class);
        verify(client,never()).complete(anyString(),any(),anySet());
    }
    @Test void providerFailureStopsWithoutPublishingAPartialSummary() {
        GroqClient client=mock(GroqClient.class);when(client.fits(anyString(),any())).thenReturn(true);
        when(client.complete(anyString(),any(),anySet())).thenThrow(GroqClient.unavailable("Try later"));
        assertThatThrownBy(()->new ThemeGenerator(client).generate(comments(5))).isInstanceOf(ResponseStatusException.class);
        verify(client,times(1)).complete(anyString(),any(),anySet());
    }
}
