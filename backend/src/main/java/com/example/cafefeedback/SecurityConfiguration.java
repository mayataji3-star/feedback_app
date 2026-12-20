package com.example.cafefeedback;

import java.time.OffsetDateTime;
import java.util.Locale;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfiguration {
    @Bean
    UserDetailsService userDetailsService(JdbcTemplate jdbc) {
        return email -> {
            String normalized = email.strip().toLowerCase(Locale.ROOT);
            var users = jdbc.query("SELECT id,email,password_hash,created_at FROM users WHERE lower(email) = ?",
                (row, number) -> new AccountPrincipal(row.getLong("id"), row.getString("email"),
                    row.getString("password_hash"), row.getObject("created_at", OffsetDateTime.class)), normalized);
            if (users.isEmpty()) throw new UsernameNotFoundException("Account not found");
            return users.getFirst();
        };
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, ObjectMapper json,
            @Value("${server.servlet.session.cookie.secure:false}") boolean secureCookies) throws Exception {
        CookieCsrfTokenRepository csrfCookies = CookieCsrfTokenRepository.withHttpOnlyFalse();
        csrfCookies.setCookieCustomizer(cookie -> cookie.path("/").sameSite("Lax").secure(secureCookies));
        http
            .csrf(csrf -> csrf
                .csrfTokenRepository(csrfCookies)
                .csrfTokenRequestHandler(new SpaCsrfTokenRequestHandler()))
            .addFilterBefore(new FeedbackAuthenticationFilter(json), CsrfFilter.class)
            .authorizeHttpRequests(access -> access
                .requestMatchers(HttpMethod.GET, "/api/auth/csrf", "/actuator/health", "/api/health").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/auth/signup", "/api/auth/login", "/api/auth/invitation").permitAll()
                .requestMatchers("/api/**").authenticated()
                .anyRequest().permitAll())
            .requestCache(AbstractHttpConfigurer::disable)
            .httpBasic(AbstractHttpConfigurer::disable)
            .formLogin(form -> form
                .loginPage("/")
                .loginProcessingUrl("/api/auth/login")
                .usernameParameter("email")
                .successHandler((request, response, authentication) -> {
                    response.setContentType("application/json");
                    json.writeValue(response.getOutputStream(), ((AccountPrincipal) authentication.getPrincipal()).account());
                })
                .failureHandler((request, response, exception) -> {
                    response.setStatus(401);
                    response.setContentType("application/json");
                    json.writeValue(response.getOutputStream(), new ApiExceptionHandler.ApiError("Email or password is incorrect."));
                }))
            .logout(logout -> logout
                .logoutUrl("/api/auth/logout")
                .invalidateHttpSession(true)
                .clearAuthentication(true)
                .deleteCookies("JSESSIONID")
                .logoutSuccessHandler((request, response, authentication) -> response.setStatus(204)))
            .exceptionHandling(errors -> errors
                .authenticationEntryPoint((request, response, exception) -> {
                    response.setStatus(401);
                    response.setContentType("application/json");
                    json.writeValue(response.getOutputStream(), new ApiExceptionHandler.ApiError("Please log in to continue."));
                })
                .accessDeniedHandler((request, response, exception) -> {
                    response.setStatus(403);
                    response.setContentType("application/json");
                    json.writeValue(response.getOutputStream(), new ApiExceptionHandler.ApiError("Your session changed or expired. Refresh the page and try again."));
                }));
        return http.build();
    }
}
