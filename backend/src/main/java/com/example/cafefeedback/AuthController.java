package com.example.cafefeedback;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final UserAccountService accounts;
    public AuthController(UserAccountService accounts) { this.accounts = accounts; }

    public record SignupRequest(
        @NotBlank(message = "Enter your email.")
        @Email(message = "Enter a valid email.")
        @Size(max = 254, message = "Email must be at most 254 characters.") String email,
        @NotBlank(message = "Enter a password with at least 12 characters.")
        @Size(min = 12, max = 72, message = "Use a password with at least 12 characters and at most 72 UTF-8 bytes.") String password
    ) {
        @Override public String toString() { return "SignupRequest[credentials redacted]"; }
    }
    public record CsrfDetails(String token, String headerName) {}

    @GetMapping("/csrf")
    public CsrfDetails csrf(CsrfToken token) { return new CsrfDetails(token.getToken(), token.getHeaderName()); }

    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED)
    public UserAccount signup(@Valid @RequestBody SignupRequest request) {
        return accounts.create(request.email(), request.password());
    }

    @GetMapping("/me")
    public UserAccount me(@AuthenticationPrincipal AccountPrincipal principal) { return principal.account(); }
}
