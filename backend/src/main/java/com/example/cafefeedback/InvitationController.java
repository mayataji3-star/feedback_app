package com.example.cafefeedback;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
public class InvitationController {
    private final InvitationService invitations;
    private final MembershipService memberships;
    public InvitationController(InvitationService invitations, MembershipService memberships) {
        this.invitations=invitations; this.memberships=memberships;
    }
    public record InviteRequest(@NotBlank @Email @Size(max=254) String email) {}
    public record TokenRequest(@NotBlank @Size(max=128) String token) {
        @Override public String toString() { return "TokenRequest[redacted]"; }
    }
    @PostMapping("/api/invitations")
    public ResponseEntity<InvitationService.Created> create(@AuthenticationPrincipal AccountPrincipal user,
                                                           @Valid @RequestBody InviteRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(invitations.create(user.id(),request.email()));
    }
    @PostMapping("/api/auth/invitation")
    public ResponseEntity<InvitationService.Preview> preview(@Valid @RequestBody TokenRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(invitations.preview(request.token()));
    }
    @PostMapping("/api/invitations/accept")
    public ResponseEntity<Void> accept(@AuthenticationPrincipal AccountPrincipal user,
                                       @Valid @RequestBody TokenRequest request) {
        invitations.acceptExisting(request.token(),user.id());
        return ResponseEntity.noContent().build();
    }
    @GetMapping("/api/membership")
    public MembershipService.Membership membership(@AuthenticationPrincipal AccountPrincipal user) {
        return memberships.require(user.id());
    }
}
