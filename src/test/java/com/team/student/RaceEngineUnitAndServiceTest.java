package com.team.student;

import com.team.student.backend.CreateRoomRequest;
import com.team.student.backend.InputAckResponse;
import com.team.student.backend.InputBatchMessage;
import com.team.student.backend.JoinRoomRequest;
import com.team.student.backend.RaceService;
import com.team.student.backend.RaceStateResponse;
import com.team.student.backend.RoomResponse;
import com.team.student.backend.RoomService;
import com.team.student.backend.StandingEntry;
import com.team.student.database.FlagReviewStatus;
import com.team.student.database.PassageMode;
import com.team.student.database.Race;
import com.team.student.database.RaceRepository;
import com.team.student.database.RaceResult;
import com.team.student.database.RaceResultRepository;
import com.team.student.database.RaceStatus;
import com.team.student.database.Racer;
import com.team.student.database.RacerRepository;
import com.team.student.database.Role;
import com.team.student.database.Room;
import com.team.student.database.RoomRepository;
import com.team.student.database.RoomStatus;
import com.team.student.database.SuspiciousInputFlag;
import com.team.student.database.SuspiciousInputFlagRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class RaceEngineUnitAndServiceTest {

    @Autowired
    private RoomService roomService;

    @Autowired
    private RaceService raceService;

    @Autowired
    private RacerRepository racerRepository;

    @Autowired
    private RoomRepository roomRepository;

    @Autowired
    private RaceRepository raceRepository;

    @Autowired
    private RaceResultRepository resultRepository;

    @Autowired
    private SuspiciousInputFlagRepository flagRepository;

    private record Fixture(RoomResponse room, Race race, String p1, String p2) {}

    private Fixture createRunningRace(int secondsElapsed) {
        long suffix = System.nanoTime();
        String p1 = "p1_" + suffix;
        String p2 = "p2_" + suffix;
        racerRepository.save(new Racer(p1, "Player One", null, Role.RACER, false));
        racerRepository.save(new Racer(p2, "Player Two", null, Role.RACER, false));

        RoomResponse roomResp = roomService.createRoom(p1, new CreateRoomRequest(p1, true, PassageMode.GENERAL));
        roomService.joinRoom(roomResp.roomCode(), p2, new JoinRoomRequest(p2));

        Room room = roomRepository.findByCodeIgnoreCase(roomResp.roomCode()).orElseThrow();
        room.setStatus(RoomStatus.RACING);
        roomRepository.save(room);

        Race race = raceRepository.findById(roomResp.raceId()).orElseThrow();
        race.setStartsAt(Instant.now().minusSeconds(secondsElapsed));
        race.setEndsAt(Instant.now().plusSeconds(90));
        race.setStatus(RaceStatus.RUNNING);
        race = raceRepository.save(race);

        return new Fixture(roomResp, race, p1, p2);
    }

    @Test
    void typingReconstructionWithBackspaceCorrectionCalculatesAccurateWpmAndAccuracy() throws Exception {
        Fixture f = createRunningRace(15);
        String passage = f.race().getPassageText();
        assertThat(passage.length()).isGreaterThan(25);

        // Type first 10 chars with 1 mistake at index 5
        String first10 = passage.substring(0, 5) + "!" + passage.substring(6, 10);
        InputAckResponse ack0 = raceService.acceptInput(f.race().getId(), f.p1(),
            new InputBatchMessage(f.p1(), 0, 0, first10, 0, false));
        assertThat(ack0.accepted()).isTrue();
        assertThat(ack0.reconstructedLength()).isEqualTo(10);
        assertThat(ack0.totalAttempts()).isEqualTo(10);
        assertThat(ack0.correctAttempts()).isEqualTo(9);

        // Backspace 5 chars from offset 5..10 and retype cleanly in realistic batches
        InputAckResponse ack1 = raceService.acceptInput(f.race().getId(), f.p1(),
            new InputBatchMessage(f.p1(), 5, 5, "", 1, false));
        assertThat(ack1.accepted()).isTrue();
        assertThat(ack1.reconstructedLength()).isEqualTo(5);

        long seq = 2;
        int offset = 5;
        InputAckResponse finalAck = ack1;
        while (offset < passage.length()) {
            Thread.sleep(700);
            int end = Math.min(passage.length(), offset + 12);
            String chunk = passage.substring(offset, end);
            finalAck = raceService.acceptInput(f.race().getId(), f.p1(),
                new InputBatchMessage(f.p1(), offset, 0, chunk, seq++, end == passage.length()));
            assertThat(finalAck.accepted()).isTrue();
            offset = end;
        }

        assertThat(finalAck.completed()).isTrue();
        assertThat(finalAck.flagged()).isFalse();

        // Accuracy reflects historical mistake: (9 + rest.length()) / (10 + rest.length())
        int restLen = passage.length() - 5;
        int expectedTotal = 10 + restLen;
        int expectedCorrect = 9 + restLen;
        double expectedAccuracy = Math.round((expectedCorrect * 100.0 / expectedTotal) * 100.0) / 100.0;
        assertThat(finalAck.accuracy()).isEqualTo(expectedAccuracy);
        assertThat(finalAck.wpm()).isGreaterThan(10.0);

        RaceResult saved = resultRepository.findByRaceIdAndUsernameIgnoreCase(f.race().getId(), f.p1()).orElseThrow();
        assertThat(saved.isVerified()).isTrue();
        assertThat(saved.isCompleted()).isTrue();
        assertThat(saved.getFinalTypedLength()).isEqualTo(passage.length());

        // Further input after player finished is rejected
        InputAckResponse afterFinish = raceService.acceptInput(f.race().getId(), f.p1(),
            new InputBatchMessage(f.p1(), passage.length(), 0, "x", 3, false));
        assertThat(afterFinish.accepted()).isFalse();
    }

    @Test
    void rejectsOversizedInvalidOffsetSequencesPrematureAndUnauthorizedInput() {
        Fixture f = createRunningRace(20);
        String passage = f.race().getPassageText();

        // Premature completion claim at offset 0
        InputAckResponse premature = raceService.acceptInput(f.race().getId(), f.p1(),
            new InputBatchMessage(f.p1(), 0, 0, passage.substring(0, 3), 0, true));
        assertThat(premature.completed()).isFalse();
        assertThat(premature.flagged()).isTrue();
        assertThat(flagRepository.findByRaceIdAndUsernameIgnoreCase(f.race().getId(), f.p1()))
            .anyMatch(flag -> "PREMATURE_COMPLETION".equals(flag.getCategory()));

        // Duplicate sequence 0
        InputAckResponse dupSeq = raceService.acceptInput(f.race().getId(), f.p1(),
            new InputBatchMessage(f.p1(), 3, 0, "abc", 0, false));
        assertThat(dupSeq.accepted()).isFalse();
        assertThat(dupSeq.resyncRequired()).isTrue();

        // Missing sequence gap (seq 5 instead of 1)
        InputAckResponse gapSeq = raceService.acceptInput(f.race().getId(), f.p1(),
            new InputBatchMessage(f.p1(), 3, 0, "abc", 5, false));
        assertThat(gapSeq.accepted()).isFalse();
        assertThat(gapSeq.resyncRequired()).isTrue();

        // Invalid offset (offset 10 when buffer length is 3)
        InputAckResponse badOffset = raceService.acceptInput(f.race().getId(), f.p1(),
            new InputBatchMessage(f.p1(), 10, 0, "abc", 1, false));
        assertThat(badOffset.accepted()).isFalse();
        assertThat(badOffset.resyncRequired()).isTrue();

        // Oversized > 128 chars
        String big = "a".repeat(129);
        InputAckResponse oversized = raceService.acceptInput(f.race().getId(), f.p1(),
            new InputBatchMessage(f.p1(), 3, 0, big, 1, false));
        assertThat(oversized.accepted()).isFalse();
        assertThat(flagRepository.findByRaceIdAndUsernameIgnoreCase(f.race().getId(), f.p1()))
            .anyMatch(flag -> "OVERSIZED_BATCH".equals(flag.getCategory()));

        // Unauthorized non-participant
        String outsider = "outsider_" + System.nanoTime();
        racerRepository.save(new Racer(outsider, "Outsider", null, Role.GUEST, true));
        assertThatThrownBy(() -> raceService.acceptInput(f.race().getId(), outsider,
            new InputBatchMessage(outsider, 0, 0, "hi", 0, false)))
            .isInstanceOf(ResponseStatusException.class);
        assertThat(flagRepository.findByRaceIdAndUsernameIgnoreCase(f.race().getId(), outsider))
            .anyMatch(flag -> "UNAUTHORIZED_PARTICIPANT".equals(flag.getCategory()));

        // Input before race starts (new WAITING room)
        RoomResponse waitingRoom = roomService.createRoom(f.p1(), new CreateRoomRequest(f.p1(), true, PassageMode.EASY));
        InputAckResponse beforeStart = raceService.acceptInput(waitingRoom.raceId(), f.p1(),
            new InputBatchMessage(f.p1(), 0, 0, "ab", 0, false));
        assertThat(beforeStart.accepted()).isFalse();
        assertThat(flagRepository.findByRaceIdAndUsernameIgnoreCase(waitingRoom.raceId(), f.p1()))
            .anyMatch(flag -> "BEFORE_START".equals(flag.getCategory()));
    }

    @Test
    void detectsImpossibleBurstAndFlagsWithoutTreatingDisconnectAsCheating() {
        Fixture f = createRunningRace(1);
        String passage = f.race().getPassageText();

        // Burst: 10 chars then 50 chars immediately (< 250ms)
        raceService.acceptInput(f.race().getId(), f.p1(),
            new InputBatchMessage(f.p1(), 0, 0, passage.substring(0, 10), 0, false));
        InputAckResponse burstAck = raceService.acceptInput(f.race().getId(), f.p1(),
            new InputBatchMessage(f.p1(), 10, 0, passage.substring(10, Math.min(passage.length(), 60)), 1, false));
        assertThat(burstAck.flagged()).isTrue();
        List<SuspiciousInputFlag> flags = flagRepository.findByRaceIdAndUsernameIgnoreCase(f.race().getId(), f.p1());
        assertThat(flags).anyMatch(fl -> "INPUT_BURST".equals(fl.getCategory()));

        // Player 2 disconnects -> must NOT be flagged as cheating
        raceService.markDisconnected(f.race().getId(), f.p2());
        RaceResult p2Result = resultRepository.findByRaceIdAndUsernameIgnoreCase(f.race().getId(), f.p2()).orElseThrow();
        assertThat(p2Result.isDisconnected()).isTrue();
        assertThat(p2Result.isUnfinished()).isTrue();
        assertThat(p2Result.isFlagged()).isFalse();
        assertThat(p2Result.isVerified()).isFalse();
    }

    @Test
    void handlesReconnectionGraceRaceTimeoutLiveStandingsAndDuplicatePrevention() throws Exception {
        Fixture f = createRunningRace(10);
        String passage = f.race().getPassageText();

        // P1 types 15 chars, P2 types 5 chars
        raceService.acceptInput(f.race().getId(), f.p1(),
            new InputBatchMessage(f.p1(), 0, 0, passage.substring(0, 15), 0, false));
        raceService.acceptInput(f.race().getId(), f.p2(),
            new InputBatchMessage(f.p2(), 0, 0, passage.substring(0, 5), 0, false));

        List<StandingEntry> standings = raceService.getStandingsSnapshot(f.race().getId());
        assertThat(standings).hasSize(2);
        assertThat(standings.get(0).username()).isEqualTo(f.p1());
        assertThat(standings.get(0).position()).isEqualTo(1);
        assertThat(standings.get(1).username()).isEqualTo(f.p2());

        // P1 disconnects then reconnects immediately -> cancels grace timer & restores state
        raceService.handlePlayerDisconnected(f.race().getId(), f.p1());
        raceService.handlePlayerReconnected(f.race().getId(), f.p1());
        Thread.sleep(2300); // > 2s test grace period
        assertThat(resultRepository.existsByRaceIdAndUsername(f.race().getId(), f.p1())).isFalse();

        RaceStateResponse state = raceService.getRaceStateForParticipant(f.race().getId(), f.p1());
        assertThat(state.reconstructedText()).isEqualTo(passage.substring(0, 15));
        assertThat(state.nextSequence()).isEqualTo(1);

        // Timeout race -> finalizes both as unfinished, marks race TIMED_OUT
        raceService.timeoutRace(f.race().getId());
        Race timedOut = raceRepository.findById(f.race().getId()).orElseThrow();
        assertThat(timedOut.getStatus()).isEqualTo(RaceStatus.TIMED_OUT);
        assertThat(resultRepository.findByRaceIdOrderByPositionAsc(f.race().getId())).hasSize(2);

        // Database unique constraint prevents duplicate result per race & username
        assertThatThrownBy(() -> resultRepository.saveAndFlush(new RaceResult(
            f.race().getId(), f.p1(), 15, 15, 30.0, 100.0, false, false, Instant.now()
        ))).isInstanceOf(DataIntegrityViolationException.class);
    }
}
