package com.team.student.backend;

import com.team.student.database.PassageMode;
import com.team.student.database.RaceResult;
import com.team.student.database.RaceResultRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/api/leaderboards")
public class LeaderboardController {

    private final RaceResultRepository resultRepository;

    public LeaderboardController(RaceResultRepository resultRepository) {
        this.resultRepository = resultRepository;
    }

    @GetMapping
    public Map<String, Object> getLeaderboard(
        @RequestParam(defaultValue = "all") String window,
        @RequestParam(required = false) PassageMode mode,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        String normalizedWindow = window == null ? "all" : window.trim().toLowerCase(Locale.ROOT);
        Instant since = resolveWindowStartUtc(normalizedWindow);

        Page<RaceResult> resultPage = resultRepository.findLeaderboard(since, mode, PageRequest.of(safePage, safeSize));
        List<RaceResult> rows = resultPage.getContent();
        List<Map<String, Object>> content = new ArrayList<>(rows.size());
        long offset = (long) safePage * safeSize;

        for (int i = 0; i < rows.size(); i++) {
            RaceResult r = rows.get(i);
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("rank", offset + i + 1);
            entry.put("raceId", r.getRaceId());
            entry.put("username", r.getUsername());
            entry.put("displayName", r.getDisplayName());
            entry.put("passageMode", r.getPassageMode().name());
            entry.put("wpm", r.getWpm());
            entry.put("accuracy", r.getAccuracy());
            entry.put("completionTimeMs", r.getCompletionTimeMs());
            entry.put("submittedAt", r.getSubmittedAt().toString());
            content.add(entry);
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("window", normalizedWindow);
        response.put("mode", mode != null ? mode.name() : "ALL");
        response.put("page", resultPage.getNumber());
        response.put("size", resultPage.getSize());
        response.put("totalElements", resultPage.getTotalElements());
        response.put("totalPages", resultPage.getTotalPages());
        response.put("content", content);
        return response;
    }

    static Instant resolveWindowStartUtc(String window) {
        LocalDate todayUtc = LocalDate.now(ZoneOffset.UTC);
        return switch (window) {
            case "daily" -> todayUtc.atStartOfDay(ZoneOffset.UTC).toInstant();
            case "weekly" -> todayUtc.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                .atStartOfDay(ZoneOffset.UTC).toInstant();
            case "monthly" -> todayUtc.withDayOfMonth(1).atStartOfDay(ZoneOffset.UTC).toInstant();
            case "all" -> null;
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Invalid leaderboard window: " + window + ". Allowed: daily, weekly, monthly, all");
        };
    }
}
