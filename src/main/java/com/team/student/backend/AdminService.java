package com.team.student.backend;

import com.team.student.database.FlagReviewStatus;
import com.team.student.database.PassageRepository;
import com.team.student.database.Race;
import com.team.student.database.RaceRepository;
import com.team.student.database.RaceResult;
import com.team.student.database.RaceResultRepository;
import com.team.student.database.RaceStatus;
import com.team.student.database.Racer;
import com.team.student.database.RacerRepository;
import com.team.student.database.Role;
import com.team.student.database.Room;
import com.team.student.database.RoomParticipantRepository;
import com.team.student.database.RoomRepository;
import com.team.student.database.RoomStatus;
import com.team.student.database.SuspiciousInputFlag;
import com.team.student.database.SuspiciousInputFlagRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class AdminService {

    private final RacerRepository racerRepository;
    private final RoomRepository roomRepository;
    private final RoomParticipantRepository participantRepository;
    private final RaceRepository raceRepository;
    private final RaceResultRepository resultRepository;
    private final PassageRepository passageRepository;
    private final SuspiciousInputFlagRepository flagRepository;

    public AdminService(RacerRepository racerRepository,
                        RoomRepository roomRepository,
                        RoomParticipantRepository participantRepository,
                        RaceRepository raceRepository,
                        RaceResultRepository resultRepository,
                        PassageRepository passageRepository,
                        SuspiciousInputFlagRepository flagRepository) {
        this.racerRepository = racerRepository;
        this.roomRepository = roomRepository;
        this.participantRepository = participantRepository;
        this.raceRepository = raceRepository;
        this.resultRepository = resultRepository;
        this.passageRepository = passageRepository;
        this.flagRepository = flagRepository;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getOverview() {
        Map<String, Object> overview = new LinkedHashMap<>();
        overview.put("totalRacers", racerRepository.count());
        overview.put("registeredRacers", racerRepository.countByGuestFalse());
        overview.put("guestRacers", racerRepository.countByGuestTrue());
        overview.put("activeRooms", roomRepository.countByStatusIn(List.of(RoomStatus.WAITING, RoomStatus.COUNTDOWN, RoomStatus.RACING)));
        overview.put("activeRaces", raceRepository.countByStatusIn(List.of(RaceStatus.WAITING, RaceStatus.COUNTDOWN, RaceStatus.RUNNING)));
        overview.put("completedRaces", raceRepository.countByStatus(RaceStatus.COMPLETED) + raceRepository.countByStatus(RaceStatus.TIMED_OUT));
        overview.put("totalPassages", passageRepository.count());
        overview.put("activePassages", passageRepository.countByActiveTrue());
        overview.put("totalFlags", flagRepository.count());
        overview.put("pendingReviews", flagRepository.countByReviewStatus(FlagReviewStatus.PENDING));
        return overview;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listRacers() {
        return racerRepository.findAllByOrderByCreatedAtDesc().stream()
            .map(r -> {
                List<RaceResult> results = resultRepository.findByUsernameIgnoreCaseOrderBySubmittedAtDesc(r.getUsername());
                Map<String, Object> dto = new LinkedHashMap<>();
                dto.put("id", r.getId());
                dto.put("username", r.getUsername());
                dto.put("displayName", r.getDisplayName());
                dto.put("role", r.getRole().name());
                dto.put("guest", r.isGuest());
                dto.put("enabled", r.isEnabled());
                dto.put("createdAt", r.getCreatedAt().toString());
                dto.put("totalRaces", results.size());
                dto.put("verifiedRaces", results.stream().filter(RaceResult::isVerified).count());
                dto.put("flaggedRaces", results.stream().filter(RaceResult::isFlagged).count());
                return dto;
            })
            .toList();
    }

    @Transactional
    public Map<String, Object> updateRacerStatus(Long racerId, boolean enabled, String adminUsername) {
        Racer racer = racerRepository.findById(racerId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Racer not found"));
        if (racer.getUsername().equalsIgnoreCase(adminUsername) && !enabled) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot disable your own admin account");
        }
        if (racer.getRole() == Role.ADMIN && !enabled) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot disable an admin account");
        }
        racer.setEnabled(enabled);
        racerRepository.save(racer);
        return Map.of("id", racer.getId(), "username", racer.getUsername(), "enabled", racer.isEnabled());
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listRooms() {
        return roomRepository.findTop50ByOrderByCreatedAtDesc().stream()
            .map(r -> {
                Map<String, Object> dto = new LinkedHashMap<>();
                dto.put("id", r.getId());
                dto.put("code", r.getCode());
                dto.put("hostUsername", r.getHostUsername());
                dto.put("inviteOnly", r.isInviteOnly());
                dto.put("status", r.getStatus().name());
                dto.put("passageTitle", r.getPassage().getTitle());
                dto.put("passageMode", r.getPassage().getMode().name());
                dto.put("participantCount", participantRepository.countByRoomId(r.getId()));
                dto.put("createdAt", r.getCreatedAt().toString());
                return dto;
            })
            .toList();
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listRaces() {
        return raceRepository.findTop50ByOrderByCreatedAtDesc().stream()
            .map(race -> {
                List<RaceResult> results = resultRepository.findByRaceIdOrderByPositionAsc(race.getId());
                Map<String, Object> dto = new LinkedHashMap<>();
                dto.put("id", race.getId());
                dto.put("roomCode", race.getRoomCode());
                dto.put("status", race.getStatus().name());
                dto.put("passageTitle", race.getPassageTitle());
                dto.put("passageMode", race.getPassageMode() != null ? race.getPassageMode().name() : null);
                dto.put("startsAt", race.getStartsAt() != null ? race.getStartsAt().toString() : null);
                dto.put("completedAt", race.getCompletedAt() != null ? race.getCompletedAt().toString() : null);
                dto.put("results", results.stream().map(rr -> Map.<String, Object>of(
                    "username", rr.getUsername(),
                    "position", rr.getPosition(),
                    "wpm", rr.getWpm(),
                    "accuracy", rr.getAccuracy(),
                    "verified", rr.isVerified(),
                    "flagged", rr.isFlagged(),
                    "disconnected", rr.isDisconnected(),
                    "unfinished", rr.isUnfinished()
                )).toList());
                return dto;
            })
            .toList();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> searchFlags(FlagReviewStatus status, String category, String username, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        String cleanCategory = (category == null || category.isBlank()) ? null : category.trim();
        String cleanUser = (username == null || username.isBlank()) ? null : username.trim();

        Page<SuspiciousInputFlag> flags = flagRepository.searchFlags(
            status, cleanCategory, cleanUser, PageRequest.of(safePage, safeSize)
        );

        List<Map<String, Object>> content = flags.getContent().stream()
            .map(this::toFlagDto)
            .toList();

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("page", flags.getNumber());
        response.put("size", flags.getSize());
        response.put("totalElements", flags.getTotalElements());
        response.put("totalPages", flags.getTotalPages());
        response.put("content", content);
        return response;
    }

    @Transactional
    public Map<String, Object> reviewFlag(Long flagId, String decisionRaw, String note, String adminUsername) {
        SuspiciousInputFlag flag = flagRepository.findById(flagId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Flag not found"));

        String normalized = decisionRaw == null ? "" : decisionRaw.trim().toUpperCase(Locale.ROOT);
        FlagReviewStatus newStatus = switch (normalized) {
            case "APPROVE", "APPROVED" -> FlagReviewStatus.APPROVED;
            case "REJECT", "REJECTED" -> FlagReviewStatus.REJECTED;
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Decision must be APPROVE or REJECT");
        };

        flag.setReviewStatus(newStatus);
        flag.setReviewedBy(adminUsername);
        flag.setReviewedAt(Instant.now());
        flag.setReviewNote(note == null ? null : note.trim());
        flagRepository.save(flag);

        // Reconcile the corresponding RaceResult verification status
        resultRepository.findByRaceIdAndUsernameIgnoreCase(flag.getRaceId(), flag.getUsername())
            .ifPresent(result -> {
                List<SuspiciousInputFlag> userFlags = flagRepository.findByRaceIdAndUsernameIgnoreCase(
                    flag.getRaceId(), flag.getUsername());
                boolean anyRejected = userFlags.stream().anyMatch(f -> f.getReviewStatus() == FlagReviewStatus.REJECTED);
                boolean anyPending = userFlags.stream().anyMatch(f -> f.getReviewStatus() == FlagReviewStatus.PENDING);

                if (anyRejected) {
                    result.setFlagged(true);
                    result.setVerified(false);
                    result.setReviewStatus(FlagReviewStatus.REJECTED);
                } else if (anyPending) {
                    result.setFlagged(true);
                    result.setVerified(false);
                    result.setReviewStatus(FlagReviewStatus.PENDING);
                } else {
                    result.setFlagged(false);
                    result.setReviewStatus(FlagReviewStatus.APPROVED);
                    result.setVerified(result.isCompleted() && !result.isDisconnected() && !result.isUnfinished());
                }
                resultRepository.save(result);
            });

        return toFlagDto(flag);
    }

    private Map<String, Object> toFlagDto(SuspiciousInputFlag f) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", f.getId());
        dto.put("raceId", f.getRaceId());
        dto.put("roomCode", f.getRoomCode());
        dto.put("username", f.getUsername());
        dto.put("category", f.getCategory());
        dto.put("reason", f.getReason());
        dto.put("metadata", f.getMetadata());
        dto.put("severity", f.getSeverity());
        dto.put("reviewStatus", f.getReviewStatus().name());
        dto.put("reviewedBy", f.getReviewedBy());
        dto.put("reviewedAt", f.getReviewedAt() != null ? f.getReviewedAt().toString() : null);
        dto.put("reviewNote", f.getReviewNote());
        dto.put("createdAt", f.getCreatedAt().toString());
        return dto;
    }
}
