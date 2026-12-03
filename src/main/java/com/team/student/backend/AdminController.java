package com.team.student.backend;

import com.team.student.authentication.AuthService;
import com.team.student.database.FlagReviewStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMIN')")
public class AdminController {

    private final AdminService adminService;
    private final PassageService passageService;

    public AdminController(AdminService adminService, PassageService passageService) {
        this.adminService = adminService;
        this.passageService = passageService;
    }

    @GetMapping("/overview")
    public Map<String, Object> overview() {
        return adminService.getOverview();
    }

    @GetMapping("/racers")
    public List<Map<String, Object>> racers() {
        return adminService.listRacers();
    }

    @PatchMapping("/racers/{id}/status")
    public Map<String, Object> updateRacerStatus(@PathVariable Long id,
                                                 @RequestBody Map<String, Boolean> body,
                                                 Principal principal) {
        String adminUsername = AuthService.requireAuthenticatedUsername(principal);
        boolean enabled = body != null && Boolean.TRUE.equals(body.get("enabled"));
        return adminService.updateRacerStatus(id, enabled, adminUsername);
    }

    @GetMapping("/rooms")
    public List<Map<String, Object>> rooms() {
        return adminService.listRooms();
    }

    @GetMapping("/races")
    public List<Map<String, Object>> races() {
        return adminService.listRaces();
    }

    @GetMapping("/flags")
    public Map<String, Object> flags(
        @RequestParam(required = false) FlagReviewStatus status,
        @RequestParam(required = false) String category,
        @RequestParam(required = false) String username,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        return adminService.searchFlags(status, category, username, page, size);
    }

    @PostMapping("/flags/{id}/review")
    public Map<String, Object> reviewFlag(@PathVariable Long id,
                                          @Valid @RequestBody ReviewFlagRequest request,
                                          Principal principal) {
        String adminUsername = AuthService.requireAuthenticatedUsername(principal);
        return adminService.reviewFlag(id, request.decision(), request.note(), adminUsername);
    }

    @GetMapping("/passages")
    public List<Map<String, Object>> passages() {
        return passageService.listAllForAdmin();
    }

    @PostMapping("/passages")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> createPassage(@Valid @RequestBody PassageService.PassageRequest request) {
        return passageService.createPassage(request);
    }

    @PutMapping("/passages/{id}")
    public Map<String, Object> updatePassage(@PathVariable Long id,
                                             @Valid @RequestBody PassageService.PassageRequest request) {
        return passageService.updatePassage(id, request);
    }

    @PatchMapping("/passages/{id}/active")
    public Map<String, Object> setPassageActive(@PathVariable Long id, @RequestBody Map<String, Boolean> body) {
        boolean active = body != null && Boolean.TRUE.equals(body.get("active"));
        return passageService.setPassageActive(id, active);
    }

    @DeleteMapping("/passages/{id}")
    public Map<String, Object> deactivatePassage(@PathVariable Long id) {
        return passageService.setPassageActive(id, false);
    }

    public record ReviewFlagRequest(
        @NotBlank(message = "Decision is required (APPROVE or REJECT)") String decision,
        String note
    ) {
    }
}
