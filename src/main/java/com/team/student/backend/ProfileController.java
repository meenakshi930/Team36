package com.team.student.backend;

import com.team.student.authentication.AuthService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.Map;

@RestController
@RequestMapping("/api/profiles")
public class ProfileController {

    private final ProfileService profileService;

    public ProfileController(ProfileService profileService) {
        this.profileService = profileService;
    }

    @GetMapping("/me")
    public Map<String, Object> myProfile(Principal principal) {
        String username = AuthService.requireAuthenticatedUsername(principal);
        return profileService.getProfile(username);
    }

    @GetMapping("/{username}")
    public Map<String, Object> profileByUsername(@PathVariable String username, Principal principal) {
        AuthService.requireAuthenticatedUsername(principal);
        return profileService.getProfile(username);
    }
}
