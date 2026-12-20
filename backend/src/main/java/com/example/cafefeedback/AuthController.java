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
    private final InvitationService invitations;
    public AuthController(UserAccountService accounts, InvitationService invitations) { this.accounts = accounts; this.invitations = invitations; }

    public record SignupRequest(
        @NotBlank(message = "Enter your email.")
        @Email(message = "Enter a valid email.")
        @Size(max = 254, message = "Email must be at most 254 characters.") String email,
        @NotBlank(message = "Enter a password with at least 12 characters.")
        @Size(min = 12, max = 72, message = "Use a password with at least 12 characters and at most 72 UTF-8 bytes.") String password,
        @Size(max = 120, message = "Cafe name must be at most 120 characters.") String cafeName,
        @Size(max = 128) String invitationToken
    ) {
        @Override public String toString() { return "SignupRequest[credentials redacted]"; }
    }

    @GetMapping("/csrf")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void csrf(CsrfToken token) { token.getToken(); }

    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED)
    public UserAccount signup(@Valid @RequestBody SignupRequest request) {
        if (request.invitationToken() != null)
            return invitations.accept(request.invitationToken(), request.email(), request.password());
        return accounts.create(request.email(), request.password(), request.cafeName());
    }

    @GetMapping("/me")
    public UserAccount me(@AuthenticationPrincipal AccountPrincipal principal) { return principal.account(); }
}
