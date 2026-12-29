package com.example.cafefeedback;

import java.io.IOException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

// Runs after the session security context is loaded and before the CSRF filter.
// Anonymous feedback requests receive 401, including POSTs without a CSRF token.
// Authenticated writes still go through CSRF validation normally.
final class FeedbackAuthenticationFilter extends OncePerRequestFilter {
    private final ObjectMapper json;
    private final RequestMatcher feedback = new OrRequestMatcher(
        PathPatternRequestMatcher.withDefaults().matcher("/api/feedback"),
        PathPatternRequestMatcher.withDefaults().matcher("/api/feedback/**"),
        PathPatternRequestMatcher.withDefaults().matcher("/api/options"),
        PathPatternRequestMatcher.withDefaults().matcher("/api/reports/**"),
        PathPatternRequestMatcher.withDefaults().matcher("/api/invitations"),
        PathPatternRequestMatcher.withDefaults().matcher("/api/invitations/**"),
        PathPatternRequestMatcher.withDefaults().matcher("/api/membership"),
        PathPatternRequestMatcher.withDefaults().matcher("/api/team"),
        PathPatternRequestMatcher.withDefaults().matcher("/api/team/**")
    );

    FeedbackAuthenticationFilter(ObjectMapper json) { this.json = json; }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (feedback.matches(request) && (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken)) {
            response.setStatus(401);
            response.setContentType("application/json");
            json.writeValue(response.getOutputStream(), new ApiExceptionHandler.ApiError("Please log in to continue."));
            return;
        }
        chain.doFilter(request, response);
    }
}
