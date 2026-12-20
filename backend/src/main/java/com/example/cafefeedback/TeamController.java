package com.example.cafefeedback;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/team")
public class TeamController {
    private final TeamService team;
    public TeamController(TeamService team) { this.team=team; }
    @GetMapping
    public TeamService.Team list(@AuthenticationPrincipal AccountPrincipal user) { return team.list(user.id()); }
    @DeleteMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@AuthenticationPrincipal AccountPrincipal user,@PathVariable long userId) { team.remove(user.id(),userId); }
}
