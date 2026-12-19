package com.fantasy.domain.user.admin;

import com.fantasy.domain.league.PlayerPointsCorrectionService;
import com.fantasy.domain.league.PlayerPointsCorrectionService.Change;
import com.fantasy.domain.league.PlayerPointsCorrectionService.Preview;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/leagues/{leagueId}/players/{playerId}/points/{gameweek}")
@PreAuthorize("hasAuthority('ROLE_SUPER_ADMIN')")
public class SuperAdminPlayerPointsController {
    private final PlayerPointsCorrectionService corrections;

    public SuperAdminPlayerPointsController(PlayerPointsCorrectionService corrections) {
        this.corrections = corrections;
    }

    @GetMapping
    public Preview preview(@PathVariable long leagueId, @PathVariable int playerId, @PathVariable int gameweek) {
        return corrections.preview(leagueId, gameweek, playerId);
    }

    @PutMapping
    public Preview apply(@PathVariable long leagueId, @PathVariable int playerId, @PathVariable int gameweek,
                         @RequestBody Change change, Authentication auth) {
        return corrections.apply(leagueId, gameweek, playerId, change, Integer.parseInt(auth.getName()));
    }
}
