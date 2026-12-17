package com.example.cafefeedback;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.Clock;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

class UserAccountServiceTest {
    @Test
    void invalidEmailOrPasswordNeverReachesHashingOrDatabase() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        try (var validators = Validation.buildDefaultValidatorFactory()) {
            UserAccountService service = new UserAccountService(jdbc, encoder, Clock.systemUTC(), validators.getValidator());
            for (String email : new String[] { null, "", "not-an-email" }) {
                assertThatThrownBy(() -> service.create(email, "Example password", "Test Cafe"))
                    .isInstanceOf(jakarta.validation.ConstraintViolationException.class);
            }
            for (String password : new String[] { null, "", "x".repeat(11), "😀".repeat(6), "x".repeat(73), "é".repeat(37) }) {
                assertThatThrownBy(() -> service.create("maya@x.com", password, "Test Cafe"))
                    .isInstanceOf(IllegalArgumentException.class);
            }
            verifyNoInteractions(jdbc, encoder);
        }
    }
}
