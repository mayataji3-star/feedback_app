package com.example.cafefeedback;

import java.util.Arrays;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import java.util.List;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class FeedbackController {
    private final FeedbackService service;
    private final MembershipService memberships;

    public FeedbackController(FeedbackService service, MembershipService memberships) {
        this.service = service;
        this.memberships = memberships;
    }

    public record Choice(String value, String label) {}
    public record Options(List<Choice> sources, List<Choice> categories) {}

    @GetMapping("/feedback")
    public FeedbackService.Board list(@AuthenticationPrincipal AccountPrincipal user) {
        return service.board(user.id());
    }

    @PostMapping("/feedback")
    @ResponseStatus(HttpStatus.CREATED)
    public FeedbackEntry save(@Valid @RequestBody FeedbackRequest request,
                              @AuthenticationPrincipal AccountPrincipal user) {
        return service.save(request, user.id());
    }

    @GetMapping("/feedback/{id}")
    public FeedbackEntry get(@PathVariable long id, @AuthenticationPrincipal AccountPrincipal user) {
        return service.get(id, user.id());
    }

    public record CategoryRequest(FeedbackCategory category) {}

    @PatchMapping("/feedback/{id}/category")
    public FeedbackEntry categorise(@PathVariable long id, @AuthenticationPrincipal AccountPrincipal user,
                                    @RequestBody CategoryRequest request) {
        return service.categorise(id, user.id(), request.category());
    }

    @GetMapping("/options")
    public Options options(@AuthenticationPrincipal AccountPrincipal user) {
        memberships.require(user.id());
        return new Options(
            Arrays.stream(FeedbackSource.values()).map(x -> new Choice(x.name(), x.label())).toList(),
            Arrays.stream(FeedbackCategory.values()).map(x -> new Choice(x.name(), x.label())).toList()
        );
    }
}
