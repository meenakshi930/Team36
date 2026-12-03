package com.team.student.backend;

import com.team.student.database.FlagReviewStatus;
import com.team.student.database.PassageMode;
import com.team.student.database.Race;
import com.team.student.database.RaceRepository;
import com.team.student.database.RaceResult;
import com.team.student.database.RaceResultRepository;
import com.team.student.database.RaceStatus;
import com.team.student.database.Racer;
import com.team.student.database.RacerRepository;
import com.team.student.database.Room;
import com.team.student.database.RoomParticipant;
import com.team.student.database.RoomParticipantRepository;
import com.team.student.database.RoomRepository;
import com.team.student.database.RoomStatus;
import com.team.student.database.SuspiciousInputFlag;
import com.team.student.database.SuspiciousInputFlagRepository;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class RaceService {

    private static final long MIN_STANDINGS_BROADCAST_GAP_MS = 200L;

    private final RaceRepository raceRepository;
    private final RaceResultRepository resultRepository;
    private final RoomRepository roomRepository;
    private final RoomParticipantRepository participantRepository;
    private final RacerRepository racerRepository;
    private final SuspiciousInputFlagRepository flagRepository;
    private final SimpMessagingTemplate messagingTemplate;
    private final TaskScheduler taskScheduler;
    private final TypingRaceProperties properties;

    private final Map<Long, RaceSession> activeSessions = new ConcurrentHashMap<>();
    private final Map<Long, ScheduledFuture<?>> countdownFutures = new ConcurrentHashMap<>();
    private final Map<Long, ScheduledFuture<?>> startFutures = new ConcurrentHashMap<>();
    private final Map<Long, ScheduledFuture<?>> timeoutFutures = new ConcurrentHashMap<>();
    private final Map<Long, ScheduledFuture<?>> standingsFutures = new ConcurrentHashMap<>();
    private final Map<String, ScheduledFuture<?>> disconnectGraceFutures = new ConcurrentHashMap<>();

    public RaceService(RaceRepository raceRepository,
                       RaceResultRepository resultRepository,
                       RoomRepository roomRepository,
                       RoomParticipantRepository participantRepository,
                       RacerRepository racerRepository,
                       SuspiciousInputFlagRepository flagRepository,
                       SimpMessagingTemplate messagingTemplate,
                       @Qualifier("raceTaskScheduler") TaskScheduler taskScheduler,
                       TypingRaceProperties properties) {
        this.raceRepository = raceRepository;
        this.resultRepository = resultRepository;
        this.roomRepository = roomRepository;
        this.participantRepository = participantRepository;
        this.racerRepository = racerRepository;
        this.flagRepository = flagRepository;
        this.messagingTemplate = messagingTemplate;
        this.taskScheduler = taskScheduler;
        this.properties = properties;
    }

    public void scheduleCountdown(Race race, List<RoomParticipant> participants) {
        cancelScheduledTasks(race.getId());

        RaceSession session = new RaceSession(
            race.getId(),
            race.getRoomCode(),
            race.getPassageTitle(),
            race.getPassageMode() == null ? PassageMode.GENERAL : race.getPassageMode(),
            race.getPassageText(),
            race.getStartsAt(),
            race.getEndsAt()
        );
        for (RoomParticipant p : participants) {
            session.players.put(p.getUsername().toLowerCase(Locale.ROOT),
                new PlayerState(p.getUsername(), p.getDisplayName(), p.isConnected()));
        }
        activeSessions.put(race.getId(), session);

        publishCountdown(session);
        ScheduledFuture<?> countdown = taskScheduler.scheduleAtFixedRate(
            () -> publishCountdown(session),
            Instant.now().plusSeconds(1),
            Duration.ofSeconds(1)
        );
        countdownFutures.put(race.getId(), countdown);

        ScheduledFuture<?> startFuture = taskScheduler.schedule(
            () -> startRace(race.getId()),
            race.getStartsAt()
        );
        startFutures.put(race.getId(), startFuture);

        ScheduledFuture<?> timeoutFuture = taskScheduler.schedule(
            () -> timeoutRace(race.getId()),
            race.getEndsAt()
        );
        timeoutFutures.put(race.getId(), timeoutFuture);
    }

    public void cancelRaceTasksAndSession(Long raceId) {
        cancelScheduledTasks(raceId);
        activeSessions.remove(raceId);
    }

    private void publishCountdown(RaceSession session) {
        if (session.finalized.get()) return;
        long seconds = Math.max(0, Duration.between(Instant.now(), session.startsAt).toSeconds());
        messagingTemplate.convertAndSend("/topic/rooms/" + session.roomCode, Map.of(
            "type", "COUNTDOWN",
            "raceId", session.raceId,
            "roomCode", session.roomCode,
            "seconds", seconds,
            "startsAt", session.startsAt.toString()
        ));
    }

    @Transactional
    public void startRace(Long raceId) {
        cancelFuture(countdownFutures, raceId);
        cancelFuture(startFutures, raceId);

        Race race = raceRepository.findById(raceId).orElse(null);
        if (race == null || race.getStatus() == RaceStatus.CANCELLED || race.getStatus() == RaceStatus.COMPLETED
            || race.getStatus() == RaceStatus.TIMED_OUT || race.getStatus() == RaceStatus.RUNNING) {
            return;
        }

        List<RoomParticipant> dbParticipants = participantRepository.findByRoomCodeIgnoreCaseOrderByJoinedAtAsc(race.getRoomCode());
        if (dbParticipants.isEmpty()) {
            race.setStatus(RaceStatus.CANCELLED);
            raceRepository.save(race);
            cancelRaceTasksAndSession(raceId);
            return;
        }

        Instant actualStart = Instant.now();
        if (race.getStartsAt() == null || actualStart.isAfter(race.getStartsAt())) {
            race.setStartsAt(actualStart);
        }
        if (race.getEndsAt() == null || !race.getEndsAt().isAfter(race.getStartsAt())) {
            race.setEndsAt(race.getStartsAt().plusSeconds(properties.getRace().getDurationSeconds()));
        }
        race.setStatus(RaceStatus.RUNNING);
        raceRepository.save(race);

        roomRepository.findByCodeIgnoreCase(race.getRoomCode()).ifPresent(room -> {
            room.setStatus(RoomStatus.RACING);
            roomRepository.save(room);
        });

        RaceSession session = getOrCreateSession(race, dbParticipants);
        session.startsAt = race.getStartsAt();
        session.endsAt = race.getEndsAt();

        // Reschedule timeout relative to actual endsAt if needed
        cancelFuture(timeoutFutures, raceId);
        timeoutFutures.put(raceId, taskScheduler.schedule(
            () -> timeoutRace(raceId),
            session.endsAt
        ));

        long intervalMs = Math.max(200L, properties.getRace().getStandingsIntervalMs());
        ScheduledFuture<?> standingsFuture = taskScheduler.scheduleAtFixedRate(
            () -> broadcastStandings(raceId, false),
            Instant.now().plusMillis(intervalMs),
            Duration.ofMillis(intervalMs)
        );
        standingsFutures.put(raceId, standingsFuture);

        Map<String, Object> startEvent = new LinkedHashMap<>();
        startEvent.put("type", "RACE_STARTED");
        startEvent.put("raceId", race.getId());
        startEvent.put("roomCode", race.getRoomCode());
        startEvent.put("serverStartTime", race.getStartsAt().toString());
        startEvent.put("serverEndTime", race.getEndsAt().toString());
        startEvent.put("durationSeconds", Duration.between(race.getStartsAt(), race.getEndsAt()).toSeconds());
        startEvent.put("passageTitle", race.getPassageTitle());
        startEvent.put("passageMode", race.getPassageMode() != null ? race.getPassageMode().name() : PassageMode.GENERAL.name());
        startEvent.put("text", race.getPassageText());

        afterCommit(() -> {
            messagingTemplate.convertAndSend("/topic/rooms/" + race.getRoomCode(), startEvent);
            broadcastStandings(raceId, true);
        });
    }

    @PreDestroy
    public void shutdown() {
        countdownFutures.keySet().stream().toList().forEach(id -> cancelFuture(countdownFutures, id));
        startFutures.keySet().stream().toList().forEach(id -> cancelFuture(startFutures, id));
        timeoutFutures.keySet().stream().toList().forEach(id -> cancelFuture(timeoutFutures, id));
        standingsFutures.keySet().stream().toList().forEach(id -> cancelFuture(standingsFutures, id));
        disconnectGraceFutures.keySet().stream().toList().forEach(k -> cancelFuture(disconnectGraceFutures, k));
        activeSessions.clear();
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

    @Transactional(noRollbackFor = ResponseStatusException.class)
    public InputAckResponse acceptInput(Long raceId, String authenticatedUsername, InputBatchMessage message) {
        if (authenticatedUsername == null || authenticatedUsername.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }

        Race race = raceRepository.findById(raceId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Race not found"));

        // Reject identity impersonation
        if (message.username() != null && !message.username().isBlank()
            && !message.username().trim().equalsIgnoreCase(authenticatedUsername)) {
            recordSuspiciousFlag(race.getId(), race.getRoomCode(), authenticatedUsername,
                "UNAUTHORIZED_PARTICIPANT",
                "Username in input payload ('" + message.username() + "') does not match authenticated session",
                Map.of("claimedUsername", message.username(), "authenticatedUsername", authenticatedUsername),
                "HIGH");
            sendPrivateAck(authenticatedUsername, rejectedAck(raceId, message.clientSequence(), 0, 0, "",
                false, "Identity impersonation rejected", 0, 0, 0, 0, 0, 0, false, true));
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cannot submit input as another user");
        }

        // Verify participant membership
        if (!participantRepository.existsByRoomCodeIgnoreCaseAndUsernameIgnoreCase(race.getRoomCode(), authenticatedUsername)) {
            recordSuspiciousFlag(race.getId(), race.getRoomCode(), authenticatedUsername,
                "UNAUTHORIZED_PARTICIPANT",
                "Non-participant attempted to submit typing input",
                Map.of("raceId", raceId, "roomCode", race.getRoomCode()),
                "HIGH");
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You are not a participant of this race");
        }

        if (race.getStatus() == RaceStatus.WAITING || race.getStatus() == RaceStatus.COUNTDOWN) {
            recordSuspiciousFlag(race.getId(), race.getRoomCode(), authenticatedUsername,
                "BEFORE_START",
                "Typing input submitted before race started (status: " + race.getStatus() + ")",
                Map.of("clientSequence", message.clientSequence(), "offset", message.batchStartOffset()),
                "MEDIUM");
            InputAckResponse ack = rejectedAck(raceId, message.clientSequence(), 0, 0, "",
                false, "Race has not started yet", 0, 0, 0, 0, 0, 0, false, true);
            sendPrivateAck(authenticatedUsername, ack);
            return ack;
        }

        if (race.getStatus() != RaceStatus.RUNNING) {
            recordSuspiciousFlag(race.getId(), race.getRoomCode(), authenticatedUsername,
                "AFTER_COMPLETION",
                "Typing input submitted after race ended (status: " + race.getStatus() + ")",
                Map.of("clientSequence", message.clientSequence(), "raceStatus", race.getStatus().name()),
                "LOW");
            InputAckResponse ack = rejectedAck(raceId, message.clientSequence(), 0, 0, "",
                false, "Race has already ended", 0, 0, 0, 0, 0, 0, false, false);
            sendPrivateAck(authenticatedUsername, ack);
            return ack;
        }

        RaceSession session = getOrCreateSession(race,
            participantRepository.findByRoomCodeIgnoreCaseOrderByJoinedAtAsc(race.getRoomCode()));
        PlayerState player = session.players.computeIfAbsent(
            authenticatedUsername.toLowerCase(Locale.ROOT),
            k -> {
                Racer r = racerRepository.findByUsernameIgnoreCase(authenticatedUsername).orElse(null);
                return new PlayerState(authenticatedUsername, r != null ? r.getDisplayName() : authenticatedUsername, true);
            }
        );

        InputAckResponse ack;
        boolean shouldFinalizePlayer = false;
        boolean shouldCheckAllDone = false;

        synchronized (player) {
            player.connected = true;

            if (player.completed || player.unfinished || player.resultSaved) {
                recordSuspiciousFlag(race.getId(), race.getRoomCode(), authenticatedUsername,
                    "AFTER_COMPLETION",
                    "Input submitted after player already reached terminal state",
                    Map.of("clientSequence", message.clientSequence()),
                    "MEDIUM");
                ack = buildAck(raceId, false, message.clientSequence(), player, false,
                    "You have already finished this race");
                sendPrivateAck(authenticatedUsername, ack);
                return ack;
            }

            long nowMs = System.currentTimeMillis();
            Instant now = Instant.ofEpochMilli(nowMs);
            TypingRaceProperties.AntiCheatConfig ac = properties.getAnticheat();

            // Rate-limiting check (messages in last 1000ms)
            while (!player.messageTimestamps.isEmpty() && nowMs - player.messageTimestamps.peekFirst() > 1000L) {
                player.messageTimestamps.pollFirst();
            }
            player.messageTimestamps.addLast(nowMs);
            if (player.messageTimestamps.size() > ac.getMaxMessagesPerSecond()) {
                player.flagged = true;
                player.violationCount++;
                recordSuspiciousFlag(race.getId(), race.getRoomCode(), authenticatedUsername,
                    "RATE_LIMIT",
                    "Input message rate exceeded " + ac.getMaxMessagesPerSecond() + " messages/sec",
                    Map.of("messagesPerSec", player.messageTimestamps.size()),
                    "HIGH");
                ack = buildAck(raceId, false, message.clientSequence(), player, true,
                    "Rate limit exceeded");
                sendPrivateAck(authenticatedUsername, ack);
                return ack;
            }

            String text = message.text() == null ? "" : message.text();
            int deleteCount = message.deleteCount();
            int offset = message.batchStartOffset();

            // Batch size & basic bounds validation
            if (text.length() > ac.getMaxBatchSize() || deleteCount > ac.getMaxBatchSize()) {
                player.flagged = true;
                player.violationCount++;
                recordSuspiciousFlag(race.getId(), race.getRoomCode(), authenticatedUsername,
                    "OVERSIZED_BATCH",
                    "Input batch exceeded maximum size of " + ac.getMaxBatchSize() + " characters",
                    Map.of("textLength", text.length(), "deleteCount", deleteCount),
                    "HIGH");
                ack = buildAck(raceId, false, message.clientSequence(), player, true,
                    "Input batch exceeds " + ac.getMaxBatchSize() + " characters");
                sendPrivateAck(authenticatedUsername, ack);
                return ack;
            }

            if (deleteCount == 0 && text.isEmpty()) {
                ack = buildAck(raceId, false, message.clientSequence(), player, true,
                    "Empty input batch rejected");
                sendPrivateAck(authenticatedUsername, ack);
                return ack;
            }

            // Sequence validation
            long expectedSeq = player.lastSequence + 1;
            if (message.clientSequence() == player.lastSequence) {
                player.violationCount++;
                if (player.violationCount >= ac.getMaxRepeatedViolations()) {
                    player.flagged = true;
                    recordSuspiciousFlag(race.getId(), race.getRoomCode(), authenticatedUsername,
                        "REPEATED_SUBMISSION",
                        "Repeated duplicate sequence submissions detected",
                        Map.of("clientSequence", message.clientSequence(), "violations", player.violationCount),
                        "MEDIUM");
                } else {
                    recordSuspiciousFlag(race.getId(), race.getRoomCode(), authenticatedUsername,
                        "DUPLICATE_SEQUENCE",
                        "Duplicate batch sequence number " + message.clientSequence(),
                        Map.of("clientSequence", message.clientSequence(), "expectedSequence", expectedSeq),
                        "LOW");
                }
                ack = buildAck(raceId, false, message.clientSequence(), player, true,
                    "Duplicate batch sequence; expected " + expectedSeq);
                sendPrivateAck(authenticatedUsername, ack);
                return ack;
            }
            if (message.clientSequence() != expectedSeq) {
                player.violationCount++;
                player.flagged = true;
                String detail = message.clientSequence() < expectedSeq ? "Out-of-order batch sequence" : "Missing batch sequence gap";
                recordSuspiciousFlag(race.getId(), race.getRoomCode(), authenticatedUsername,
                    "OUT_OF_ORDER_SEQUENCE",
                    detail + ": got " + message.clientSequence() + ", expected " + expectedSeq,
                    Map.of("clientSequence", message.clientSequence(), "expectedSequence", expectedSeq),
                    "MEDIUM");
                ack = buildAck(raceId, false, message.clientSequence(), player, true,
                    detail + "; resync required");
                sendPrivateAck(authenticatedUsername, ack);
                return ack;
            }

            // Offset & passage length validation
            int currentLen = player.reconstructedText.length();
            if (offset < 0 || offset > currentLen || deleteCount < 0 || offset + deleteCount > currentLen) {
                player.flagged = true;
                player.violationCount++;
                recordSuspiciousFlag(race.getId(), race.getRoomCode(), authenticatedUsername,
                    "INVALID_OFFSET",
                    "Invalid batch offset " + offset + " (deleteCount=" + deleteCount + ") for length " + currentLen,
                    Map.of("offset", offset, "deleteCount", deleteCount, "currentLength", currentLen),
                    "MEDIUM");
                ack = buildAck(raceId, false, message.clientSequence(), player, true,
                    "Invalid input offset; resync required");
                sendPrivateAck(authenticatedUsername, ack);
                return ack;
            }

            int newLength = currentLen - deleteCount + text.length();
            if (newLength > session.passageText.length()) {
                player.flagged = true;
                player.violationCount++;
                recordSuspiciousFlag(race.getId(), race.getRoomCode(), authenticatedUsername,
                    "INVALID_OFFSET",
                    "Input would exceed passage length (" + newLength + " > " + session.passageText.length() + ")",
                    Map.of("newLength", newLength, "passageLength", session.passageText.length()),
                    "MEDIUM");
                ack = buildAck(raceId, false, message.clientSequence(), player, true,
                    "Input exceeds passage length");
                sendPrivateAck(authenticatedUsername, ack);
                return ack;
            }

            // Apply validated edit to authoritative server buffer
            if (deleteCount > 0) {
                player.reconstructedText.delete(offset, offset + deleteCount);
            }
            if (!text.isEmpty()) {
                player.reconstructedText.insert(offset, text);
                for (int i = 0; i < text.length(); i++) {
                    char typed = text.charAt(i);
                    char expected = session.passageText.charAt(offset + i);
                    player.totalAttempts++;
                    if (typed == expected) {
                        player.correctAttempts++;
                    } else {
                        player.incorrectAttempts++;
                    }
                }
            }
            player.lastSequence = message.clientSequence();

            // Recompute server metrics
            long rawElapsedMs = Math.max(1L, Duration.between(session.startsAt, now).toMillis());
            updateMetrics(player, session.passageText, rawElapsedMs);

            // Anti-cheat behavioral inspection
            if (!text.isEmpty()) {
                if (text.length() >= ac.getMaxBurstChars() && player.lastAcceptedAtMs > 0
                    && (nowMs - player.lastAcceptedAtMs) <= ac.getBurstWindowMs()) {
                    player.flagged = true;
                    recordSuspiciousFlag(race.getId(), race.getRoomCode(), authenticatedUsername,
                        "INPUT_BURST",
                        "Unrealistically fast burst of " + text.length() + " chars in "
                            + (nowMs - player.lastAcceptedAtMs) + " ms",
                        Map.of("chars", text.length(), "deltaMs", nowMs - player.lastAcceptedAtMs),
                        "HIGH");
                }

                // Sliding 2-second character rate window
                player.charRateWindow.addLast(new long[]{nowMs, text.length()});
                while (!player.charRateWindow.isEmpty() && nowMs - player.charRateWindow.peekFirst()[0] > 2000L) {
                    player.charRateWindow.pollFirst();
                }
                int recentChars = 0;
                for (long[] entry : player.charRateWindow) {
                    recentChars += (int) entry[1];
                }
                if (recentChars >= 30 && player.charRateWindow.size() >= 2) {
                    long windowSpanMs = Math.max(200L, nowMs - player.charRateWindow.peekFirst()[0]);
                    double cps = recentChars / (windowSpanMs / 1000.0);
                    if (cps > ac.getMaxCharsPerSecond()) {
                        player.flagged = true;
                        recordSuspiciousFlag(race.getId(), race.getRoomCode(), authenticatedUsername,
                            "HIGH_SUBMISSION_RATE",
                            String.format(Locale.ROOT, "Submission rate %.1f chars/sec exceeds threshold %.1f",
                                cps, ac.getMaxCharsPerSecond()),
                            Map.of("charsPerSecond", round(cps), "recentChars", recentChars),
                            "HIGH");
                    }
                }

                if (player.reconstructedText.length() >= 25 && player.wpm > ac.getMaxWpmThreshold()) {
                    player.flagged = true;
                    recordSuspiciousFlag(race.getId(), race.getRoomCode(), authenticatedUsername,
                        "IMPOSSIBLE_SPEED",
                        String.format(Locale.ROOT, "Observed typing speed %.2f WPM exceeds %.2f WPM",
                            player.wpm, ac.getMaxWpmThreshold()),
                        Map.of("wpm", player.wpm, "typedLength", player.reconstructedText.length()),
                        "HIGH");
                }
            }
            player.lastAcceptedAtMs = nowMs;

            // Check completion strictly from server reconstructed state
            boolean reachedPassageEnd = player.reconstructedText.length() == session.passageText.length();
            if (message.finished() && !reachedPassageEnd) {
                player.flagged = true;
                recordSuspiciousFlag(race.getId(), race.getRoomCode(), authenticatedUsername,
                    "PREMATURE_COMPLETION",
                    "Client claimed race completion at " + player.reconstructedText.length()
                        + "/" + session.passageText.length() + " characters",
                    Map.of("reconstructedLength", player.reconstructedText.length(),
                        "passageLength", session.passageText.length()),
                    "HIGH");
            } else if (reachedPassageEnd) {
                if (session.passageText.length() >= 20 && rawElapsedMs < ac.getMinCompletionMs()) {
                    player.flagged = true;
                    recordSuspiciousFlag(race.getId(), race.getRoomCode(), authenticatedUsername,
                        "IMPOSSIBLE_SPEED",
                        "Passage completed in " + rawElapsedMs + " ms (below minimum " + ac.getMinCompletionMs() + " ms)",
                        Map.of("completionTimeMs", rawElapsedMs, "passageLength", session.passageText.length()),
                        "HIGH");
                }
                player.completed = true;
                player.completionTimeMs = rawElapsedMs;
                player.completedAt = now;
                shouldFinalizePlayer = true;
                shouldCheckAllDone = true;
            }

            ack = buildAck(raceId, true, message.clientSequence(), player, false,
                player.completed ? "Race completed" : "Batch accepted");
        }

        sendPrivateAck(authenticatedUsername, ack);

        if (shouldFinalizePlayer) {
            persistPlayerResult(session, player, false, false);
            broadcastStandings(raceId, true);
            if (shouldCheckAllDone) {
                checkAndCompleteRace(session);
            }
        } else {
            long nowMs = System.currentTimeMillis();
            if (nowMs - session.lastStandingsBroadcastMs >= MIN_STANDINGS_BROADCAST_GAP_MS) {
                broadcastStandings(raceId, false);
            }
        }

        return ack;
    }

    public void handlePlayerDisconnected(Long raceId, String username) {
        if (raceId == null || username == null) return;
        RaceSession session = activeSessions.get(raceId);
        if (session == null || session.finalized.get()) return;

        PlayerState player = session.players.get(username.toLowerCase(Locale.ROOT));
        if (player == null) return;

        synchronized (player) {
            if (player.completed || player.unfinished || player.resultSaved) {
                return;
            }
            player.connected = false;
        }

        participantRepository.findByRoomCodeIgnoreCaseAndUsernameIgnoreCase(session.roomCode, username)
            .ifPresent(p -> {
                p.setConnected(false);
                p.setLastSeenAt(Instant.now());
                participantRepository.save(p);
            });

        messagingTemplate.convertAndSend("/topic/races/" + raceId, Map.of(
            "type", "PLAYER_DISCONNECTED",
            "raceId", raceId,
            "username", player.username,
            "displayName", player.displayName,
            "graceSeconds", properties.getRace().getReconnectGraceSeconds()
        ));
        broadcastStandings(raceId, true);

        String graceKey = raceId + ":" + username.toLowerCase(Locale.ROOT);
        cancelFuture(disconnectGraceFutures, graceKey);
        int graceSeconds = Math.max(1, properties.getRace().getReconnectGraceSeconds());
        ScheduledFuture<?> graceFuture = taskScheduler.schedule(
            () -> markDisconnected(raceId, username),
            Instant.now().plusSeconds(graceSeconds)
        );
        disconnectGraceFutures.put(graceKey, graceFuture);
    }

    public void handlePlayerReconnected(Long raceId, String username) {
        if (raceId == null || username == null) return;
        String graceKey = raceId + ":" + username.toLowerCase(Locale.ROOT);
        cancelFuture(disconnectGraceFutures, graceKey);

        RaceSession session = activeSessions.get(raceId);
        if (session == null || session.finalized.get()) return;

        PlayerState player = session.players.get(username.toLowerCase(Locale.ROOT));
        if (player != null) {
            synchronized (player) {
                player.connected = true;
            }
            participantRepository.findByRoomCodeIgnoreCaseAndUsernameIgnoreCase(session.roomCode, username)
                .ifPresent(p -> {
                    p.setConnected(true);
                    p.setLastSeenAt(Instant.now());
                    participantRepository.save(p);
                });
            messagingTemplate.convertAndSend("/topic/races/" + raceId, Map.of(
                "type", "PLAYER_RECONNECTED",
                "raceId", raceId,
                "username", player.username,
                "displayName", player.displayName
            ));
            broadcastStandings(raceId, true);
        }
    }

    @Transactional
    public void handlePlayerLeft(Long raceId, String username) {
        String graceKey = raceId + ":" + username.toLowerCase(Locale.ROOT);
        cancelFuture(disconnectGraceFutures, graceKey);
        Race race = raceRepository.findById(raceId).orElse(null);
        if (race == null) return;

        if (race.getStatus() == RaceStatus.RUNNING) {
            markDisconnected(raceId, username);
        } else if (race.getStatus() == RaceStatus.COUNTDOWN) {
            RaceSession session = activeSessions.get(raceId);
            if (session != null) {
                session.players.remove(username.toLowerCase(Locale.ROOT));
            }
        }
    }

    @Transactional
    public void markDisconnected(Long raceId, String username) {
        String graceKey = raceId + ":" + username.toLowerCase(Locale.ROOT);
        cancelFuture(disconnectGraceFutures, graceKey);

        Race race = raceRepository.findById(raceId).orElse(null);
        if (race == null || race.getStatus() == RaceStatus.COMPLETED || race.getStatus() == RaceStatus.TIMED_OUT
            || race.getStatus() == RaceStatus.CANCELLED) {
            return;
        }
        if (resultRepository.existsByRaceIdAndUsername(raceId, username)) {
            return;
        }

        RaceSession session = getOrCreateSession(race,
            participantRepository.findByRoomCodeIgnoreCaseOrderByJoinedAtAsc(race.getRoomCode()));
        PlayerState player = session.players.computeIfAbsent(
            username.toLowerCase(Locale.ROOT),
            k -> new PlayerState(username, username, false)
        );

        synchronized (player) {
            if (player.completed || player.resultSaved) {
                return;
            }
            player.connected = false;
            player.unfinished = true;
            if (race.getStartsAt() != null && race.getStatus() == RaceStatus.RUNNING) {
                long elapsedMs = Math.max(1000L, Duration.between(race.getStartsAt(), Instant.now()).toMillis());
                updateMetrics(player, session.passageText, elapsedMs);
            }
        }

        // Network disconnection alone is NOT treated as cheating (flagged stays whatever anti-cheat saw)
        persistPlayerResult(session, player, true, true);
        broadcastStandings(raceId, true);
        checkAndCompleteRace(session);
    }

    @Transactional
    public void timeoutRace(Long raceId) {
        Race race = raceRepository.findById(raceId).orElse(null);
        if (race == null || race.getStatus() == RaceStatus.COMPLETED
            || race.getStatus() == RaceStatus.TIMED_OUT || race.getStatus() == RaceStatus.CANCELLED) {
            return;
        }

        RaceSession session = getOrCreateSession(race,
            participantRepository.findByRoomCodeIgnoreCaseOrderByJoinedAtAsc(race.getRoomCode()));

        if (!session.finalized.compareAndSet(false, true)) {
            return;
        }

        Instant now = Instant.now();
        boolean anyUnfinished = false;
        long raceElapsedMs = race.getStartsAt() != null
            ? Math.max(1000L, Duration.between(race.getStartsAt(), now).toMillis())
            : 1000L;

        for (PlayerState player : session.players.values()) {
            synchronized (player) {
                if (!player.completed && !player.resultSaved) {
                    anyUnfinished = true;
                    player.unfinished = true;
                    updateMetrics(player, session.passageText, raceElapsedMs);
                    persistPlayerResult(session, player, !player.connected, true);
                } else if (player.unfinished) {
                    anyUnfinished = true;
                }
            }
        }

        finalizeRaceEntity(race, session, anyUnfinished ? RaceStatus.TIMED_OUT : RaceStatus.COMPLETED, now);
    }

    @Transactional
    public RaceStateResponse getRaceStateForParticipant(Long raceId, String username) {
        Race race = raceRepository.findById(raceId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Race not found"));

        boolean isParticipant = participantRepository.existsByRoomCodeIgnoreCaseAndUsernameIgnoreCase(
            race.getRoomCode(), username);
        if (!isParticipant) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not a participant in this race");
        }

        RaceSession session = activeSessions.get(raceId);
        boolean revealPassage = race.getStatus() == RaceStatus.RUNNING
            || race.getStatus() == RaceStatus.COMPLETED
            || race.getStatus() == RaceStatus.TIMED_OUT;

        long remainingSeconds = 0;
        if (race.getStatus() == RaceStatus.COUNTDOWN && race.getStartsAt() != null) {
            remainingSeconds = Math.max(0, Duration.between(Instant.now(), race.getStartsAt()).toSeconds());
        } else if (race.getStatus() == RaceStatus.RUNNING && race.getEndsAt() != null) {
            remainingSeconds = Math.max(0, Duration.between(Instant.now(), race.getEndsAt()).toSeconds());
        }

        PlayerState player = session != null ? session.players.get(username.toLowerCase(Locale.ROOT)) : null;
        if (player != null) {
            synchronized (player) {
                List<StandingEntry> standings = computeStandings(session);
                return new RaceStateResponse(
                    race.getId(),
                    race.getRoomCode(),
                    race.getStatus().name(),
                    race.getPassageTitle(),
                    race.getPassageMode() != null ? race.getPassageMode().name() : PassageMode.GENERAL.name(),
                    race.getPassageText().length(),
                    revealPassage ? race.getPassageText() : null,
                    race.getStartsAt() != null ? race.getStartsAt().toString() : null,
                    race.getEndsAt() != null ? race.getEndsAt().toString() : null,
                    remainingSeconds,
                    player.reconstructedText.toString(),
                    player.lastSequence + 1,
                    player.wpm,
                    player.accuracy,
                    player.progressPercent,
                    player.totalAttempts,
                    player.correctAttempts,
                    player.incorrectAttempts,
                    player.completed,
                    player.unfinished,
                    player.flagged,
                    standings
                );
            }
        }

        // Completed/historical race from DB
        Optional<RaceResult> savedOpt = resultRepository.findByRaceIdAndUsernameIgnoreCase(raceId, username);
        List<StandingEntry> finalStandings = resultRepository.findByRaceIdOrderByPositionAsc(raceId).stream()
            .map(r -> new StandingEntry(
                r.getPosition(), r.getUsername(), r.getDisplayName(), r.getProgressPercent(),
                r.getWpm(), r.getAccuracy(), !r.isDisconnected(), r.isCompleted(),
                r.isUnfinished(), r.isFlagged(), r.isCompleted() ? r.getCompletionTimeMs() : null))
            .toList();

        RaceResult saved = savedOpt.orElse(null);
        return new RaceStateResponse(
            race.getId(),
            race.getRoomCode(),
            race.getStatus().name(),
            race.getPassageTitle(),
            race.getPassageMode() != null ? race.getPassageMode().name() : PassageMode.GENERAL.name(),
            race.getPassageText().length(),
            revealPassage ? race.getPassageText() : null,
            race.getStartsAt() != null ? race.getStartsAt().toString() : null,
            race.getEndsAt() != null ? race.getEndsAt().toString() : null,
            remainingSeconds,
            "",
            0,
            saved != null ? saved.getWpm() : 0.0,
            saved != null ? saved.getAccuracy() : 0.0,
            saved != null ? saved.getProgressPercent() : 0.0,
            saved != null ? saved.getTotalChars() : 0,
            saved != null ? saved.getCorrectChars() : 0,
            saved != null ? saved.getIncorrectChars() : 0,
            saved != null && saved.isCompleted(),
            saved != null && saved.isUnfinished(),
            saved != null && saved.isFlagged(),
            finalStandings
        );
    }

    public List<StandingEntry> getStandingsSnapshot(Long raceId) {
        RaceSession session = activeSessions.get(raceId);
        if (session != null) {
            return computeStandings(session);
        }
        return resultRepository.findByRaceIdOrderByPositionAsc(raceId).stream()
            .map(r -> new StandingEntry(
                r.getPosition(), r.getUsername(), r.getDisplayName(), r.getProgressPercent(),
                r.getWpm(), r.getAccuracy(), !r.isDisconnected(), r.isCompleted(),
                r.isUnfinished(), r.isFlagged(), r.isCompleted() ? r.getCompletionTimeMs() : null))
            .toList();
    }

    private void checkAndCompleteRace(RaceSession session) {
        boolean allTerminal = !session.players.isEmpty() && session.players.values().stream()
            .allMatch(p -> p.completed || p.unfinished || p.resultSaved);
        if (!allTerminal) return;

        if (!session.finalized.compareAndSet(false, true)) {
            return;
        }
        Race race = raceRepository.findById(session.raceId).orElse(null);
        if (race == null) return;

        boolean anyUnfinished = session.players.values().stream().anyMatch(p -> p.unfinished);
        finalizeRaceEntity(race, session, anyUnfinished ? RaceStatus.TIMED_OUT : RaceStatus.COMPLETED, Instant.now());
    }

    private void finalizeRaceEntity(Race race, RaceSession session, RaceStatus terminalStatus, Instant completedAt) {
        cancelScheduledTasks(race.getId());

        List<StandingEntry> finalStandings = computeStandings(session);
        Map<String, Integer> positions = new LinkedHashMap<>();
        for (StandingEntry entry : finalStandings) {
            positions.put(entry.username().toLowerCase(Locale.ROOT), entry.position());
        }

        List<RaceResult> persisted = resultRepository.findByRaceIdOrderByPositionAsc(race.getId());
        for (RaceResult rr : persisted) {
            Integer pos = positions.get(rr.getUsername().toLowerCase(Locale.ROOT));
            if (pos != null && rr.getPosition() != pos) {
                rr.setPosition(pos);
                resultRepository.save(rr);
            }
        }

        race.setStatus(terminalStatus);
        race.setCompletedAt(completedAt);
        raceRepository.save(race);

        roomRepository.findByCodeIgnoreCase(race.getRoomCode()).ifPresent(room -> {
            room.setStatus(RoomStatus.FINISHED);
            roomRepository.save(room);
        });

        Map<String, Object> finishedEvent = new LinkedHashMap<>();
        finishedEvent.put("type", "RACE_FINISHED");
        finishedEvent.put("raceId", race.getId());
        finishedEvent.put("roomCode", race.getRoomCode());
        finishedEvent.put("status", terminalStatus.name());
        finishedEvent.put("standings", finalStandings);

        afterCommit(() -> {
            messagingTemplate.convertAndSend("/topic/races/" + race.getId(), finishedEvent);
            messagingTemplate.convertAndSend("/topic/rooms/" + race.getRoomCode(), finishedEvent);
        });

        activeSessions.remove(race.getId());
    }

    private void persistPlayerResult(RaceSession session, PlayerState player, boolean disconnected, boolean unfinished) {
        synchronized (player) {
            if (player.resultSaved || resultRepository.existsByRaceIdAndUsername(session.raceId, player.username)) {
                player.resultSaved = true;
                return;
            }
            List<StandingEntry> currentStandings = computeStandings(session);
            int position = currentStandings.stream()
                .filter(s -> s.username().equalsIgnoreCase(player.username))
                .map(StandingEntry::position)
                .findFirst()
                .orElse(currentStandings.size() + 1);

            boolean completed = player.completed && !unfinished && !disconnected;
            boolean hasPendingOrRejectedFlags = flagRepository.existsByRaceIdAndUsernameIgnoreCaseAndReviewStatusIn(
                session.raceId, player.username, List.of(FlagReviewStatus.PENDING, FlagReviewStatus.REJECTED));
            boolean flagged = player.flagged || hasPendingOrRejectedFlags;
            boolean verified = completed && !flagged && !disconnected && !unfinished;
            FlagReviewStatus reviewStatus = flagged ? FlagReviewStatus.PENDING : FlagReviewStatus.NONE;

            RaceResult result = resultRepository.save(new RaceResult(
                session.raceId,
                player.username,
                player.displayName,
                session.passageMode,
                player.totalAttempts,
                player.correctAttempts,
                player.incorrectAttempts,
                player.reconstructedText.length(),
                player.progressPercent,
                player.wpm,
                player.accuracy,
                position,
                player.completionTimeMs,
                completed,
                unfinished,
                flagged,
                disconnected,
                verified,
                reviewStatus,
                Instant.now()
            ));
            player.resultSaved = true;

            Map<String, Object> event = new LinkedHashMap<>();
            event.put("type", "RACE_RESULT");
            event.put("raceId", result.getRaceId());
            event.put("username", result.getUsername());
            event.put("displayName", result.getDisplayName());
            event.put("position", result.getPosition());
            event.put("wpm", result.getWpm());
            event.put("accuracy", result.getAccuracy());
            event.put("totalChars", result.getTotalChars());
            event.put("correctChars", result.getCorrectChars());
            event.put("incorrectChars", result.getIncorrectChars());
            event.put("completionTimeMs", result.getCompletionTimeMs());
            event.put("completed", result.isCompleted());
            event.put("unfinished", result.isUnfinished());
            event.put("flagged", result.isFlagged());
            event.put("disconnected", result.isDisconnected());
            event.put("verified", result.isVerified());
            messagingTemplate.convertAndSend("/topic/races/" + session.raceId, event);
        }
    }

    private void broadcastStandings(Long raceId, boolean force) {
        RaceSession session = activeSessions.get(raceId);
        if (session == null || session.finalized.get()) return;

        long nowMs = System.currentTimeMillis();
        if (!force && (nowMs - session.lastStandingsBroadcastMs) < MIN_STANDINGS_BROADCAST_GAP_MS) {
            return;
        }
        session.lastStandingsBroadcastMs = nowMs;

        Instant now = Instant.ofEpochMilli(nowMs);
        long elapsedSeconds = session.startsAt != null ? Math.max(0, Duration.between(session.startsAt, now).toSeconds()) : 0;
        long remainingSeconds = session.endsAt != null ? Math.max(0, Duration.between(now, session.endsAt).toSeconds()) : 0;

        // Refresh live WPM for active players based on current clock
        for (PlayerState player : session.players.values()) {
            synchronized (player) {
                if (!player.completed && !player.unfinished && session.startsAt != null) {
                    long rawElapsedMs = Math.max(1L, Duration.between(session.startsAt, now).toMillis());
                    updateMetrics(player, session.passageText, rawElapsedMs);
                }
            }
        }

        List<StandingEntry> standings = computeStandings(session);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "STANDINGS_UPDATE");
        payload.put("raceId", session.raceId);
        payload.put("roomCode", session.roomCode);
        payload.put("elapsedSeconds", elapsedSeconds);
        payload.put("remainingSeconds", remainingSeconds);
        payload.put("standings", standings);
        messagingTemplate.convertAndSend("/topic/races/" + raceId, payload);
    }

    private List<StandingEntry> computeStandings(RaceSession session) {
        List<PlayerState> snapshot = new ArrayList<>(session.players.values());
        snapshot.sort(Comparator
            // Completed players first
            .comparing((PlayerState p) -> !p.completed)
            // Disconnected/unfinished players last
            .thenComparing(p -> p.unfinished || !p.connected)
            // Among completed: fastest completionTimeMs
            .thenComparingLong(p -> p.completed ? p.completionTimeMs : Long.MAX_VALUE)
            // Among active/unfinished: highest progressPercent, accuracy, wpm
            .thenComparing(Comparator.comparingDouble((PlayerState p) -> p.progressPercent).reversed())
            .thenComparing(Comparator.comparingDouble((PlayerState p) -> p.accuracy).reversed())
            .thenComparing(Comparator.comparingDouble((PlayerState p) -> p.wpm).reversed())
            .thenComparing(p -> p.username, String.CASE_INSENSITIVE_ORDER)
        );

        List<StandingEntry> result = new ArrayList<>(snapshot.size());
        for (int i = 0; i < snapshot.size(); i++) {
            PlayerState p = snapshot.get(i);
            synchronized (p) {
                result.add(new StandingEntry(
                    i + 1,
                    p.username,
                    p.displayName,
                    p.progressPercent,
                    p.wpm,
                    p.accuracy,
                    p.connected,
                    p.completed,
                    p.unfinished,
                    p.flagged,
                    p.completed ? p.completionTimeMs : null
                ));
            }
        }
        return result;
    }

    private void updateMetrics(PlayerState player, String passageText, long rawElapsedMs) {
        int currentLen = Math.min(player.reconstructedText.length(), passageText.length());
        int currentCorrect = 0;
        for (int i = 0; i < currentLen; i++) {
            if (player.reconstructedText.charAt(i) == passageText.charAt(i)) {
                currentCorrect++;
            }
        }
        double effectiveSeconds = Math.max(1.0, rawElapsedMs / 1000.0);
        double minutes = effectiveSeconds / 60.0;
        player.wpm = round((currentCorrect / 5.0) / minutes);
        player.accuracy = round(player.totalAttempts == 0 ? 0.0 : (player.correctAttempts * 100.0) / player.totalAttempts);
        player.progressPercent = passageText.isEmpty() ? 0.0 : round((currentLen * 100.0) / passageText.length());
    }

    private RaceSession getOrCreateSession(Race race, List<RoomParticipant> participants) {
        return activeSessions.computeIfAbsent(race.getId(), id -> {
            RaceSession s = new RaceSession(
                race.getId(),
                race.getRoomCode(),
                race.getPassageTitle(),
                race.getPassageMode() == null ? PassageMode.GENERAL : race.getPassageMode(),
                race.getPassageText(),
                race.getStartsAt() != null ? race.getStartsAt() : Instant.now(),
                race.getEndsAt() != null ? race.getEndsAt() : Instant.now().plusSeconds(properties.getRace().getDurationSeconds())
            );
            for (RoomParticipant p : participants) {
                s.players.put(p.getUsername().toLowerCase(Locale.ROOT),
                    new PlayerState(p.getUsername(), p.getDisplayName(), p.isConnected()));
            }
            return s;
        });
    }

    private void recordSuspiciousFlag(Long raceId, String roomCode, String username,
                                      String category, String reason, Map<String, Object> metadata, String severity) {
        String metaJson = metadata == null ? "{}" : metadata.toString();
        if (metaJson.length() > 1900) {
            metaJson = metaJson.substring(0, 1900);
        }
        SuspiciousInputFlag flag = flagRepository.save(
            new SuspiciousInputFlag(raceId, roomCode, username, category, reason, metaJson, severity)
        );

        // If a RaceResult already existed (rare edge case), mark it flagged & unverified
        resultRepository.findByRaceIdAndUsernameIgnoreCase(raceId, username).ifPresent(rr -> {
            rr.setFlagged(true);
            rr.setVerified(false);
            rr.setReviewStatus(FlagReviewStatus.PENDING);
            resultRepository.save(rr);
        });

        messagingTemplate.convertAndSendToUser(username, "/queue/errors", Map.of(
            "type", "SUSPICIOUS_FLAG",
            "flagId", flag.getId(),
            "raceId", raceId,
            "category", category,
            "reason", reason
        ));
    }

    private void sendPrivateAck(String username, InputAckResponse ack) {
        messagingTemplate.convertAndSendToUser(username, "/queue/acks", ack);
    }

    private InputAckResponse buildAck(Long raceId, boolean accepted, long clientSequence,
                                      PlayerState player, boolean resyncRequired, String reason) {
        return new InputAckResponse(
            raceId,
            accepted,
            clientSequence,
            player.lastSequence + 1,
            player.reconstructedText.length(),
            resyncRequired ? player.reconstructedText.toString() : null,
            resyncRequired,
            reason,
            player.wpm,
            player.accuracy,
            player.progressPercent,
            player.totalAttempts,
            player.correctAttempts,
            player.incorrectAttempts,
            player.completed,
            player.flagged
        );
    }

    private InputAckResponse rejectedAck(Long raceId, long clientSequence, long nextSequence,
                                         int reconstructedLength, String reconstructedText,
                                         boolean resyncRequired, String reason,
                                         double wpm, double accuracy, double progressPercent,
                                         int totalAttempts, int correctAttempts, int incorrectAttempts,
                                         boolean completed, boolean flagged) {
        return new InputAckResponse(
            raceId, false, clientSequence, nextSequence, reconstructedLength,
            resyncRequired ? reconstructedText : null, resyncRequired, reason,
            wpm, accuracy, progressPercent, totalAttempts, correctAttempts, incorrectAttempts,
            completed, flagged
        );
    }

    private void cancelScheduledTasks(Long raceId) {
        cancelFuture(countdownFutures, raceId);
        cancelFuture(startFutures, raceId);
        cancelFuture(timeoutFutures, raceId);
        cancelFuture(standingsFutures, raceId);
        String prefix = raceId + ":";
        disconnectGraceFutures.keySet().stream()
            .filter(k -> k.startsWith(prefix))
            .toList()
            .forEach(k -> cancelFuture(disconnectGraceFutures, k));
    }

    private <K> void cancelFuture(Map<K, ScheduledFuture<?>> map, K key) {
        ScheduledFuture<?> future = map.remove(key);
        if (future != null) {
            future.cancel(false);
        }
    }

    private double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private static final class RaceSession {
        private final Long raceId;
        private final String roomCode;
        private final String passageTitle;
        private final PassageMode passageMode;
        private final String passageText;
        private volatile Instant startsAt;
        private volatile Instant endsAt;
        private volatile long lastStandingsBroadcastMs;
        private final AtomicBoolean finalized = new AtomicBoolean(false);
        private final Map<String, PlayerState> players = new ConcurrentHashMap<>();

        private RaceSession(Long raceId, String roomCode, String passageTitle, PassageMode passageMode,
                            String passageText, Instant startsAt, Instant endsAt) {
            this.raceId = raceId;
            this.roomCode = roomCode;
            this.passageTitle = passageTitle;
            this.passageMode = passageMode;
            this.passageText = passageText;
            this.startsAt = startsAt;
            this.endsAt = endsAt;
        }
    }

    private static final class PlayerState {
        private final String username;
        private final String displayName;
        private final StringBuilder reconstructedText = new StringBuilder();
        private final Deque<Long> messageTimestamps = new ArrayDeque<>();
        private final Deque<long[]> charRateWindow = new ArrayDeque<>();
        private int totalAttempts;
        private int correctAttempts;
        private int incorrectAttempts;
        private long lastSequence = -1;
        private long lastAcceptedAtMs;
        private int violationCount;
        private double wpm;
        private double accuracy;
        private double progressPercent;
        private boolean connected;
        private boolean completed;
        private boolean unfinished;
        private boolean flagged;
        private boolean resultSaved;
        private long completionTimeMs;
        private Instant completedAt;

        private PlayerState(String username, String displayName, boolean connected) {
            this.username = username;
            this.displayName = displayName != null ? displayName : username;
            this.connected = connected;
        }
    }
}
