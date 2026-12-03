package com.team.student.backend;

import com.team.student.database.Race;
import com.team.student.database.RaceRepository;
import com.team.student.database.RaceResult;
import com.team.student.database.RaceResultRepository;
import com.team.student.database.Racer;
import com.team.student.database.RacerRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ProfileService {

    private final RacerRepository racerRepository;
    private final RaceResultRepository resultRepository;
    private final RaceRepository raceRepository;

    public ProfileService(RacerRepository racerRepository,
                          RaceResultRepository resultRepository,
                          RaceRepository raceRepository) {
        this.racerRepository = racerRepository;
        this.resultRepository = resultRepository;
        this.raceRepository = raceRepository;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getProfile(String username) {
        Racer racer = racerRepository.findByUsernameIgnoreCase(username)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Racer profile not found"));

        List<RaceResult> allResults = resultRepository.findByUsernameIgnoreCaseOrderBySubmittedAtDesc(racer.getUsername());
        List<Long> raceIds = allResults.stream().map(RaceResult::getRaceId).distinct().toList();
        Map<Long, Race> racesById = raceIds.isEmpty()
            ? Map.of()
            : raceRepository.findAllById(raceIds).stream().collect(Collectors.toMap(Race::getId, Function.identity()));

        long totalRaces = allResults.size();
        long completedRaces = allResults.stream().filter(r -> r.isCompleted() && !r.isUnfinished() && !r.isDisconnected()).count();
        long verifiedRaces = allResults.stream().filter(RaceResult::isVerified).count();
        long flaggedRaces = allResults.stream().filter(RaceResult::isFlagged).count();
        long unfinishedRaces = allResults.stream().filter(r -> r.isUnfinished() || r.isDisconnected()).count();
        long totalWins = allResults.stream()
            .filter(r -> r.getPosition() == 1 && r.isCompleted() && !r.isFlagged() && !r.isUnfinished() && !r.isDisconnected())
            .count();

        List<RaceResult> verifiedList = allResults.stream()
            .filter(RaceResult::isVerified)
            .toList();

        double averageWpm = verifiedList.isEmpty() ? 0.0
            : round(verifiedList.stream().mapToDouble(RaceResult::getWpm).average().orElse(0.0));
        double bestWpm = verifiedList.isEmpty() ? 0.0
            : round(verifiedList.stream().mapToDouble(RaceResult::getWpm).max().orElse(0.0));
        double averageAccuracy = verifiedList.isEmpty() ? 0.0
            : round(verifiedList.stream().mapToDouble(RaceResult::getAccuracy).average().orElse(0.0));
        double bestAccuracy = verifiedList.isEmpty() ? 0.0
            : round(verifiedList.stream().mapToDouble(RaceResult::getAccuracy).max().orElse(0.0));

        List<Map<String, Object>> recentHistory = allResults.stream()
            .limit(30)
            .map(r -> {
                Race race = racesById.get(r.getRaceId());
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("raceId", r.getRaceId());
                item.put("roomCode", race != null ? race.getRoomCode() : null);
                item.put("passageTitle", race != null ? race.getPassageTitle() : "Race #" + r.getRaceId());
                item.put("passageMode", r.getPassageMode().name());
                item.put("wpm", r.getWpm());
                item.put("accuracy", r.getAccuracy());
                item.put("position", r.getPosition());
                item.put("completionTimeMs", r.getCompletionTimeMs());
                item.put("progressPercent", r.getProgressPercent());
                item.put("verified", r.isVerified());
                item.put("flagged", r.isFlagged());
                item.put("disconnected", r.isDisconnected());
                item.put("unfinished", r.isUnfinished());
                item.put("resultStatus", classifyStatus(r));
                item.put("submittedAt", r.getSubmittedAt().toString());
                return item;
            })
            .toList();

        // Chronological trend points for WPM & accuracy charts (up to last 40 verified races)
        List<Map<String, Object>> trends = new ArrayList<>();
        List<RaceResult> chronological = new ArrayList<>(verifiedList);
        Collections.reverse(chronological);
        int startIdx = Math.max(0, chronological.size() - 40);
        for (int i = startIdx; i < chronological.size(); i++) {
            RaceResult r = chronological.get(i);
            trends.add(Map.of(
                "index", i - startIdx + 1,
                "raceId", r.getRaceId(),
                "wpm", r.getWpm(),
                "accuracy", r.getAccuracy(),
                "passageMode", r.getPassageMode().name(),
                "submittedAt", r.getSubmittedAt().toString()
            ));
        }

        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("username", racer.getUsername());
        profile.put("displayName", racer.getDisplayName());
        profile.put("role", racer.getRole().name());
        profile.put("guest", racer.isGuest());
        profile.put("memberSince", racer.getCreatedAt().toString());
        profile.put("totalRacesPlayed", totalRaces);
        profile.put("completedRaces", completedRaces);
        profile.put("verifiedRaces", verifiedRaces);
        profile.put("flaggedRaces", flaggedRaces);
        profile.put("unfinishedRaces", unfinishedRaces);
        profile.put("totalWins", totalWins);
        profile.put("averageWpm", averageWpm);
        profile.put("bestWpm", bestWpm);
        profile.put("averageAccuracy", averageAccuracy);
        profile.put("bestAccuracy", bestAccuracy);
        profile.put("recentHistory", recentHistory);
        profile.put("trends", trends);
        return profile;
    }

    private String classifyStatus(RaceResult r) {
        if (r.isFlagged()) return "FLAGGED";
        if (r.isDisconnected()) return "DISCONNECTED";
        if (r.isUnfinished() || !r.isCompleted()) return "UNFINISHED";
        return "VERIFIED";
    }

    private double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
