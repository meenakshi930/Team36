package com.team.student.backend;

import com.team.student.database.Passage;
import com.team.student.database.PassageMode;
import com.team.student.database.PassageRepository;
import com.team.student.database.Race;
import com.team.student.database.RaceRepository;
import com.team.student.database.RaceStatus;
import com.team.student.database.Racer;
import com.team.student.database.RacerRepository;
import com.team.student.database.Room;
import com.team.student.database.RoomParticipant;
import com.team.student.database.RoomParticipantRepository;
import com.team.student.database.RoomRepository;
import com.team.student.database.RoomStatus;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class RoomService {

    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private final RoomRepository roomRepository;
    private final RoomParticipantRepository participantRepository;
    private final RaceRepository raceRepository;
    private final RacerRepository racerRepository;
    private final PassageRepository passageRepository;
    private final RaceService raceService;
    private final SimpMessagingTemplate messagingTemplate;
    private final TypingRaceProperties properties;
    private final SecureRandom random = new SecureRandom();
    private final ConcurrentHashMap<String, Object> roomLocks = new ConcurrentHashMap<>();
    private final Object matchmakingLock = new Object();

    public RoomService(RoomRepository roomRepository,
                       RoomParticipantRepository participantRepository,
                       RaceRepository raceRepository,
                       RacerRepository racerRepository,
                       PassageRepository passageRepository,
                       RaceService raceService,
                       SimpMessagingTemplate messagingTemplate,
                       TypingRaceProperties properties) {
        this.roomRepository = roomRepository;
        this.participantRepository = participantRepository;
        this.raceRepository = raceRepository;
        this.racerRepository = racerRepository;
        this.passageRepository = passageRepository;
        this.raceService = raceService;
        this.messagingTemplate = messagingTemplate;
        this.properties = properties;
    }

    @Transactional
    public RoomResponse createRoom(String authenticatedUsername, CreateRoomRequest request) {
        if (request != null && request.username() != null && !request.username().isBlank()
            && !request.username().trim().equalsIgnoreCase(authenticatedUsername)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cannot create room on behalf of another user");
        }

        Racer host = requireRacer(authenticatedUsername);
        PassageMode mode = (request != null && request.mode() != null) ? request.mode() : PassageMode.GENERAL;
        Passage passage = pickPassage(mode);
        boolean inviteOnly = request != null && request.inviteOnly();

        String code = generateCode();
        int maxPlayers = Math.max(2, properties.getRace().getMaxPlayers());
        Room room = roomRepository.save(new Room(code, host.getUsername(), inviteOnly, passage, maxPlayers));
        RoomParticipant hostParticipant = participantRepository.save(new RoomParticipant(room, host, true));
        Race race = raceRepository.save(new Race(code, passage, RaceStatus.WAITING));

        return toRoomResponse(room, race, List.of(hostParticipant));
    }

    @Transactional
    public RoomResponse joinRoom(String rawCode, String authenticatedUsername, JoinRoomRequest request) {
        if (request != null && request.username() != null && !request.username().isBlank()
            && !request.username().trim().equalsIgnoreCase(authenticatedUsername)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cannot join room as another user");
        }
        String code = cleanCode(rawCode);
        Object lock = roomLocks.computeIfAbsent(code, k -> new Object());
        synchronized (lock) {
            return joinRoomLocked(code, authenticatedUsername);
        }
    }

    @Transactional
    public RoomResponse matchmake(String authenticatedUsername, MatchmakingRequest request) {
        PassageMode mode = (request != null && request.mode() != null) ? request.mode() : PassageMode.GENERAL;
        synchronized (matchmakingLock) {
            List<Room> candidates = roomRepository.findPublicRoomsByStatusAndMode(RoomStatus.WAITING, mode);
            for (Room candidate : candidates) {
                Object lock = roomLocks.computeIfAbsent(candidate.getCode().toUpperCase(Locale.ROOT), k -> new Object());
                synchronized (lock) {
                    Room locked = roomRepository.findByCodeForUpdate(candidate.getCode()).orElse(null);
                    if (locked == null || locked.isInviteOnly() || locked.getStatus() != RoomStatus.WAITING) {
                        continue;
                    }
                    if (participantRepository.existsByRoomIdAndUsernameIgnoreCase(locked.getId(), authenticatedUsername)) {
                        Race race = findLatestRace(locked.getCode());
                        List<RoomParticipant> participants = participantRepository.findByRoomIdOrderByJoinedAtAsc(locked.getId());
                        return toRoomResponse(locked, race, participants);
                    }
                    long count = participantRepository.countByRoomId(locked.getId());
                    if (count < locked.getMaxPlayers()) {
                        return joinRoomLocked(locked.getCode(), authenticatedUsername);
                    }
                }
            }
            return createRoom(authenticatedUsername, new CreateRoomRequest(authenticatedUsername, false, mode));
        }
    }

    @Transactional(readOnly = true)
    public List<RoomResponse> listPublicRooms(PassageMode mode) {
        List<Room> rooms = mode == null
            ? roomRepository.findByInviteOnlyFalseAndStatusOrderByCreatedAtAsc(RoomStatus.WAITING)
            : roomRepository.findPublicRoomsByStatusAndMode(RoomStatus.WAITING, mode);

        return rooms.stream()
            .filter(r -> !r.isInviteOnly())
            .map(r -> {
                Race race = raceRepository.findTopByRoomCodeIgnoreCaseOrderByIdDesc(r.getCode()).orElse(null);
                List<RoomParticipant> participants = participantRepository.findByRoomIdOrderByJoinedAtAsc(r.getId());
                return toRoomResponse(r, race, participants);
            })
            .toList();
    }

    @Transactional(readOnly = true)
    public RoomResponse getRoom(String rawCode, String authenticatedUsername) {
        String code = cleanCode(rawCode);
        Room room = roomRepository.findByCodeIgnoreCase(code)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Room not found"));
        if (room.isInviteOnly() && !participantRepository.existsByRoomIdAndUsernameIgnoreCase(room.getId(), authenticatedUsername)) {
            Racer caller = racerRepository.findByUsernameIgnoreCase(authenticatedUsername).orElse(null);
            if (caller == null || caller.getRole() != com.team.student.database.Role.ADMIN) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Private room access denied");
            }
        }
        Race race = findLatestRace(room.getCode());
        List<RoomParticipant> participants = participantRepository.findByRoomIdOrderByJoinedAtAsc(room.getId());
        return toRoomResponse(room, race, participants);
    }

    @Transactional
    public RoomResponse setReady(String rawCode, String authenticatedUsername, boolean ready) {
        String code = cleanCode(rawCode);
        Object lock = roomLocks.computeIfAbsent(code, k -> new Object());
        synchronized (lock) {
            Room room = roomRepository.findByCodeForUpdate(code)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Room not found"));
            if (room.getStatus() != RoomStatus.WAITING) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Cannot change ready status after countdown begins");
            }
            RoomParticipant participant = participantRepository.findByRoomIdAndUsernameIgnoreCase(room.getId(), authenticatedUsername)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "You are not in this room"));
            participant.setReady(ready);
            participant.setLastSeenAt(Instant.now());
            participantRepository.save(participant);

            List<RoomParticipant> participants = participantRepository.findByRoomIdOrderByJoinedAtAsc(room.getId());
            Race race = findLatestRace(room.getCode());

            boolean allReady = participants.size() >= properties.getRace().getMinPlayers()
                && participants.stream().allMatch(RoomParticipant::isReady);
            if (allReady) {
                return beginCountdownLocked(room, race, participants);
            }

            RoomResponse response = toRoomResponse(room, race, participants);
            broadcastRoomUpdate(response);
            return response;
        }
    }

    @Transactional
    public RoomResponse startCountdown(String rawCode, String authenticatedUsername) {
        String code = cleanCode(rawCode);
        Object lock = roomLocks.computeIfAbsent(code, k -> new Object());
        synchronized (lock) {
            Room room = roomRepository.findByCodeForUpdate(code)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Room not found"));
            if (!room.getHostUsername().equalsIgnoreCase(authenticatedUsername)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the room host can start the race");
            }
            if (room.getStatus() != RoomStatus.WAITING) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Race countdown or race has already started");
            }
            List<RoomParticipant> participants = participantRepository.findByRoomIdOrderByJoinedAtAsc(room.getId());
            if (participants.size() < properties.getRace().getMinPlayers()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "At least " + properties.getRace().getMinPlayers() + " players are required to start a multiplayer race");
            }
            Race race = findLatestRace(room.getCode());
            return beginCountdownLocked(room, race, participants);
        }
    }

    @Transactional
    public RoomResponse leaveRoom(String rawCode, String authenticatedUsername) {
        String code = cleanCode(rawCode);
        Object lock = roomLocks.computeIfAbsent(code, k -> new Object());
        synchronized (lock) {
            Room room = roomRepository.findByCodeForUpdate(code)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Room not found"));
            RoomParticipant leaving = participantRepository.findByRoomIdAndUsernameIgnoreCase(room.getId(), authenticatedUsername)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "You are not a participant of this room"));
            Race race = findLatestRace(room.getCode());

            if (room.getStatus() == RoomStatus.RACING) {
                leaving.setConnected(false);
                participantRepository.save(leaving);
                raceService.handlePlayerLeft(race.getId(), authenticatedUsername);
                List<RoomParticipant> remaining = participantRepository.findByRoomIdOrderByJoinedAtAsc(room.getId());
                RoomResponse resp = toRoomResponse(room, race, remaining);
                broadcastRoomUpdate(resp);
                return resp;
            }

            participantRepository.delete(leaving);
            participantRepository.flush();
            List<RoomParticipant> remaining = participantRepository.findByRoomIdOrderByJoinedAtAsc(room.getId());

            if (remaining.isEmpty()) {
                room.setStatus(RoomStatus.CANCELLED);
                roomRepository.save(room);
                race.setStatus(RaceStatus.CANCELLED);
                raceRepository.save(race);
                raceService.cancelRaceTasksAndSession(race.getId());
                RoomResponse resp = toRoomResponse(room, race, remaining);
                broadcastRoomUpdate(resp);
                return resp;
            }

            if (leaving.isHost()) {
                RoomParticipant newHost = remaining.get(0);
                newHost.setHost(true);
                participantRepository.save(newHost);
                room.setHostUsername(newHost.getUsername());
                roomRepository.save(room);
            }

            if (room.getStatus() == RoomStatus.COUNTDOWN) {
                raceService.handlePlayerLeft(race.getId(), authenticatedUsername);
                if (remaining.size() < properties.getRace().getMinPlayers()) {
                    raceService.cancelRaceTasksAndSession(race.getId());
                    room.setStatus(RoomStatus.WAITING);
                    roomRepository.save(room);
                    race.setStatus(RaceStatus.WAITING);
                    race.setStartsAt(null);
                    race.setEndsAt(null);
                    raceRepository.save(race);
                    messagingTemplate.convertAndSend("/topic/rooms/" + room.getCode(), Map.of(
                        "type", "COUNTDOWN_CANCELLED",
                        "roomCode", room.getCode(),
                        "reason", "Not enough players remaining to start"
                    ));
                }
            }

            RoomResponse resp = toRoomResponse(room, race, remaining);
            broadcastRoomUpdate(resp);
            return resp;
        }
    }

    private RoomResponse joinRoomLocked(String code, String authenticatedUsername) {
        Room room = roomRepository.findByCodeForUpdate(code)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Room not found"));

        if (room.getStatus() != RoomStatus.WAITING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Race has already started or room is closed");
        }
        if (participantRepository.existsByRoomIdAndUsernameIgnoreCase(room.getId(), authenticatedUsername)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You are already a participant in this room");
        }

        long currentCount = participantRepository.countByRoomId(room.getId());
        if (currentCount >= room.getMaxPlayers()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Room is full (maximum " + room.getMaxPlayers() + " racers)");
        }

        Racer racer = requireRacer(authenticatedUsername);
        participantRepository.save(new RoomParticipant(room, racer, false));

        List<RoomParticipant> participants = participantRepository.findByRoomIdOrderByJoinedAtAsc(room.getId());
        Race race = findLatestRace(room.getCode());
        RoomResponse response = toRoomResponse(room, race, participants);
        broadcastRoomUpdate(response);
        return response;
    }

    private RoomResponse beginCountdownLocked(Room room, Race race, List<RoomParticipant> participants) {
        Instant startsAt = Instant.now().plusSeconds(properties.getRace().getCountdownSeconds());
        Instant endsAt = startsAt.plusSeconds(properties.getRace().getDurationSeconds());

        room.setStatus(RoomStatus.COUNTDOWN);
        roomRepository.save(room);

        race.setStartsAt(startsAt);
        race.setEndsAt(endsAt);
        race.setStatus(RaceStatus.COUNTDOWN);
        raceRepository.save(race);

        RoomResponse response = toRoomResponse(room, race, participants);
        afterCommit(() -> {
            raceService.scheduleCountdown(race, participants);
            broadcastRoomUpdate(response);
        });
        return response;
    }

    private void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    private void broadcastRoomUpdate(RoomResponse roomResponse) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "ROOM_UPDATE");
        payload.put("room", roomResponse);
        messagingTemplate.convertAndSend("/topic/rooms/" + roomResponse.roomCode(), payload);
    }

    private Passage pickPassage(PassageMode mode) {
        List<Passage> candidates = passageRepository.findByModeAndActiveTrue(mode);
        if (candidates.isEmpty()) {
            candidates = passageRepository.findByActiveTrueOrderByModeAscTitleAsc();
        }
        if (candidates.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "No active passage configured");
        }
        return candidates.get(random.nextInt(candidates.size()));
    }

    private Racer requireRacer(String username) {
        return racerRepository.findByUsernameIgnoreCase(username)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authenticated racer not found"));
    }

    private Race findLatestRace(String roomCode) {
        return raceRepository.findTopByRoomCodeIgnoreCaseOrderByIdDesc(roomCode)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Race not found"));
    }

    private String generateCode() {
        String code;
        do {
            StringBuilder sb = new StringBuilder(6);
            for (int i = 0; i < 6; i++) {
                sb.append(CODE_ALPHABET.charAt(random.nextInt(CODE_ALPHABET.length())));
            }
            code = sb.toString();
        } while (roomRepository.findByCodeIgnoreCase(code).isPresent());
        return code;
    }

    private String cleanCode(String rawCode) {
        if (rawCode == null || rawCode.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Room code is required");
        }
        return rawCode.trim().toUpperCase(Locale.ROOT);
    }

    public RoomResponse toRoomResponse(Room room, Race race, List<RoomParticipant> participants) {
        List<ParticipantDto> participantDtos = participants.stream()
            .map(p -> new ParticipantDto(p.getUsername(), p.getDisplayName(), p.isHost(), p.isReady(), p.isConnected()))
            .toList();

        return new RoomResponse(
            room.getCode(),
            room.isInviteOnly(),
            room.getHostUsername(),
            room.getStatus().name(),
            race != null ? race.getId() : null,
            race != null ? race.getStatus().name() : null,
            room.getPassage().getTitle(),
            room.getPassage().getMode().name(),
            room.getPassage().getLength(),
            room.getMaxPlayers(),
            properties.getRace().getMinPlayers(),
            participantDtos.size(),
            race != null && race.getStartsAt() != null ? race.getStartsAt().toString() : null,
            race != null && race.getEndsAt() != null ? race.getEndsAt().toString() : null,
            participantDtos
        );
    }
}
