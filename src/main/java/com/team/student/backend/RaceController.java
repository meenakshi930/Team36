package com.team.student.backend;

import com.team.student.authentication.AuthService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.List;

@RestController
@RequestMapping("/api/races")
public class RaceController {

    private final RaceService raceService;

    public RaceController(RaceService raceService) {
        this.raceService = raceService;
    }

    @GetMapping("/{raceId}/state")
    public RaceStateResponse getRaceState(@PathVariable Long raceId, Principal principal) {
        String username = AuthService.requireAuthenticatedUsername(principal);
        return raceService.getRaceStateForParticipant(raceId, username);
    }

    @GetMapping("/{raceId}/standings")
    public List<StandingEntry> getStandings(@PathVariable Long raceId, Principal principal) {
        AuthService.requireAuthenticatedUsername(principal);
        return raceService.getStandingsSnapshot(raceId);
    }
}
