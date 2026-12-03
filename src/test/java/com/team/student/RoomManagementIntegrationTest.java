package com.team.student;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.student.backend.CreateRoomRequest;
import com.team.student.backend.JoinRoomRequest;
import com.team.student.backend.MatchmakingRequest;
import com.team.student.backend.RoomResponse;
import com.team.student.backend.RoomService;
import com.team.student.database.PassageMode;
import com.team.student.database.Racer;
import com.team.student.database.RacerRepository;
import com.team.student.database.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RoomManagementIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private RoomService roomService;

    @Autowired
    private RacerRepository racerRepository;

    private MockHttpSession createGuestSession(String nick) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/guest")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"nickname\":\"" + nick + "\"}"))
            .andExpect(status().isCreated())
            .andReturn();
        return (MockHttpSession) res.getRequest().getSession(false);
    }

    @Test
    void publicAndPrivateRoomsMatchmakingAndPassageSecrecy() throws Exception {
        MockHttpSession hostSession = createGuestSession("HostOne");
        MockHttpSession joinerSession = createGuestSession("JoinerTwo");

        // Create private room -> never exposed in public rooms or matchmaking, passage text hidden
        MvcResult privRes = mockMvc.perform(post("/api/rooms")
                .with(csrf())
                .session(hostSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"inviteOnly\":true,\"mode\":\"TECHNICAL\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.inviteOnly").value(true))
            .andExpect(jsonPath("$.status").value("WAITING"))
            .andExpect(jsonPath("$.text").doesNotExist())
            .andReturn();

        JsonNode privNode = objectMapper.readTree(privRes.getResponse().getContentAsString());
        String privateCode = privNode.get("roomCode").asText();
        long privateRaceId = privNode.get("raceId").asLong();

        // Public listing must NOT include private room
        mockMvc.perform(get("/api/rooms/public"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[?(@.roomCode == '" + privateCode + "')]").doesNotExist());

        // Matchmaking in TECHNICAL must NOT put joiner into private room
        MvcResult matchRes = mockMvc.perform(post("/api/rooms/matchmaking")
                .with(csrf())
                .session(joinerSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"mode\":\"TECHNICAL\"}"))
            .andExpect(status().isOk())
            .andReturn();
        String matchedCode = objectMapper.readTree(matchRes.getResponse().getContentAsString()).get("roomCode").asText();
        assertThat(matchedCode).isNotEqualTo(privateCode);

        // Leave matched room and join private room by invitation code
        mockMvc.perform(post("/api/rooms/" + matchedCode + "/leave").with(csrf()).session(joinerSession))
            .andExpect(status().isOk());

        mockMvc.perform(post("/api/rooms/" + privateCode + "/join")
                .with(csrf())
                .session(joinerSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.participantCount").value(2));

        // Duplicate membership rejected
        mockMvc.perform(post("/api/rooms/" + privateCode + "/join")
                .with(csrf())
                .session(joinerSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isConflict());

        // Passage text remains hidden via race state API before RUNNING
        mockMvc.perform(get("/api/races/" + privateRaceId + "/state").session(hostSession))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.text").isEmpty());
    }

    @Test
    void enforcesMinimumTwoPlayersAndCountdownStart() throws Exception {
        MockHttpSession p1 = createGuestSession("MinCheck1");
        MockHttpSession p2 = createGuestSession("MinCheck2");

        MvcResult created = mockMvc.perform(post("/api/rooms")
                .with(csrf())
                .session(p1)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"inviteOnly\":false,\"mode\":\"GENERAL\"}"))
            .andExpect(status().isCreated())
            .andReturn();
        String code = objectMapper.readTree(created.getResponse().getContentAsString()).get("roomCode").asText();

        // Cannot start with only 1 player
        mockMvc.perform(post("/api/rooms/" + code + "/start").with(csrf()).session(p1))
            .andExpect(status().isBadRequest());

        // Second player joins via matchmaking
        mockMvc.perform(post("/api/rooms/matchmaking")
                .with(csrf())
                .session(p2)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"mode\":\"GENERAL\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.roomCode").value(code))
            .andExpect(jsonPath("$.participantCount").value(2));

        // Non-host cannot start
        mockMvc.perform(post("/api/rooms/" + code + "/start").with(csrf()).session(p2))
            .andExpect(status().isForbidden());

        // Host starts synchronized countdown
        mockMvc.perform(post("/api/rooms/" + code + "/start").with(csrf()).session(p1))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("COUNTDOWN"))
            .andExpect(jsonPath("$.raceStatus").value("COUNTDOWN"));

        // Third player cannot join after countdown started
        MockHttpSession p3 = createGuestSession("LateThree");
        mockMvc.perform(post("/api/rooms/" + code + "/join")
                .with(csrf())
                .session(p3)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isConflict());
    }

    @Test
    void concurrentJoiningEnforcesEightPlayerCapacity() throws Exception {
        List<String> usernames = new ArrayList<>();
        for (int i = 0; i < 11; i++) {
            String u = "conc_user_" + i + "_" + System.nanoTime();
            racerRepository.save(new Racer(u, "Conc " + i, null, Role.GUEST, true));
            usernames.add(u);
        }

        RoomResponse room = roomService.createRoom(usernames.get(0),
            new CreateRoomRequest(usernames.get(0), true, PassageMode.EASY));
        String code = room.roomCode();

        ExecutorService pool = Executors.newFixedThreadPool(10);
        CountDownLatch ready = new CountDownLatch(10);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();

        List<Future<?>> futures = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            final String uname = usernames.get(i);
            futures.add(pool.submit(() -> {
                ready.countDown();
                go.await();
                try {
                    roomService.joinRoom(code, uname, new JoinRoomRequest(uname));
                    succeeded.incrementAndGet();
                } catch (ResponseStatusException ex) {
                    rejected.incrementAndGet();
                }
                return null;
            }));
        }
        ready.await();
        go.countDown();
        for (Future<?> f : futures) {
            f.get();
        }
        pool.shutdown();

        // Host (1) + 7 concurrent joiners = 8 max, 3 rejected
        assertThat(succeeded.get()).isEqualTo(7);
        assertThat(rejected.get()).isEqualTo(3);

        RoomResponse updated = roomService.getRoom(code, usernames.get(0));
        assertThat(updated.participantCount()).isEqualTo(8);

        // Ninth player explicit rejection check
        String extraUser = "extra_ninth_" + System.nanoTime();
        racerRepository.save(new Racer(extraUser, "Extra", null, Role.GUEST, true));
        assertThatThrownBy(() -> roomService.joinRoom(code, extraUser, new JoinRoomRequest(extraUser)))
            .isInstanceOf(ResponseStatusException.class);
    }
}
