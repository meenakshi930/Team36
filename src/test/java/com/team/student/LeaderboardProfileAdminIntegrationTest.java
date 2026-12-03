package com.team.student;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.student.database.FlagReviewStatus;
import com.team.student.database.PassageMode;
import com.team.student.database.RaceResult;
import com.team.student.database.RaceResultRepository;
import com.team.student.database.Racer;
import com.team.student.database.RacerRepository;
import com.team.student.database.Role;
import com.team.student.database.SuspiciousInputFlag;
import com.team.student.database.SuspiciousInputFlagRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LeaderboardProfileAdminIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private RacerRepository racerRepository;

    @Autowired
    private RaceResultRepository resultRepository;

    @Autowired
    private SuspiciousInputFlagRepository flagRepository;

    @Test
    void timeWindowLeaderboardsProfileTrendsAndAdminReviewFlow() throws Exception {
        long suffix = System.nanoTime();
        String user = "pro_racer_" + suffix;
        // Register user via API to get session
        MvcResult reg = mockMvc.perform(post("/api/auth/register")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "username", user,
                    "displayName", "Pro Racer",
                    "password", "Pass1234"
                ))))
            .andExpect(status().isCreated())
            .andReturn();
        MockHttpSession racerSession = (MockHttpSession) reg.getRequest().getSession(false);

        Instant now = Instant.now();
        long race1 = 900001L + (suffix % 10000);
        long race2 = race1 + 1;
        long race3 = race1 + 2;
        long race4 = race1 + 3;

        // 1. Today verified GENERAL win (95 WPM)
        resultRepository.save(new RaceResult(
            race1, user, "Pro Racer", PassageMode.GENERAL,
            100, 98, 2, 100, 100.0, 95.0, 98.0, 1, 12000L,
            true, false, false, false, true, FlagReviewStatus.NONE, now.minus(1, ChronoUnit.HOURS)
        ));
        // 2. Old verified TECHNICAL (45 days ago -> all-time only, not daily/weekly/monthly)
        resultRepository.save(new RaceResult(
            race2, user, "Pro Racer", PassageMode.TECHNICAL,
            100, 95, 5, 100, 100.0, 110.0, 95.0, 2, 11000L,
            true, false, false, false, true, FlagReviewStatus.NONE, now.minus(45, ChronoUnit.DAYS)
        ));
        // 3. Disconnected unfinished (must NOT appear on leaderboard)
        resultRepository.save(new RaceResult(
            race3, user, "Pro Racer", PassageMode.GENERAL,
            50, 50, 0, 50, 50.0, 150.0, 100.0, 3, 0L,
            false, true, false, true, false, FlagReviewStatus.NONE, now
        ));
        // 4. Flagged result (must NOT appear until admin approves)
        resultRepository.save(new RaceResult(
            race4, user, "Pro Racer", PassageMode.GENERAL,
            100, 100, 0, 100, 100.0, 130.0, 100.0, 1, 9000L,
            true, false, true, false, false, FlagReviewStatus.PENDING, now
        ));
        SuspiciousInputFlag flag = flagRepository.save(new SuspiciousInputFlag(
            race4, "ABC123", user, "INPUT_BURST", "Fast burst test", "{}", "HIGH"
        ));

        // Daily GENERAL leaderboard -> includes race1 (95.0), excludes race2 (old), race3 (disconnected), race4 (flagged)
        MvcResult dailyRes = mockMvc.perform(get("/api/leaderboards?window=daily&mode=GENERAL&page=0&size=20"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.window").value("daily"))
            .andExpect(jsonPath("$.content[?(@.username == '" + user + "')].wpm").value(95.0))
            .andReturn();
        JsonNode dailyContent = objectMapper.readTree(dailyRes.getResponse().getContentAsString()).get("content");
        assertThat(dailyContent.toString()).doesNotContain("150.0").doesNotContain("130.0").doesNotContain("110.0");

        // All-time TECHNICAL leaderboard -> includes race2 (110.0)
        mockMvc.perform(get("/api/leaderboards?window=all&mode=TECHNICAL&page=0&size=10"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content[?(@.username == '" + user + "')].wpm").value(110.0));

        // Profile stats & trends
        mockMvc.perform(get("/api/profiles/me").session(racerSession))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalRacesPlayed").value(4))
            .andExpect(jsonPath("$.verifiedRaces").value(2))
            .andExpect(jsonPath("$.flaggedRaces").value(1))
            .andExpect(jsonPath("$.unfinishedRaces").value(1))
            .andExpect(jsonPath("$.totalWins").value(1))
            .andExpect(jsonPath("$.bestWpm").value(110.0))
            .andExpect(jsonPath("$.trends.length()").value(2));

        // Admin approves flag -> race4 (130 WPM) becomes verified and appears on daily leaderboard
        MvcResult adminLogin = mockMvc.perform(post("/api/auth/login")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "username", "admin",
                    "password", "Admin@12345"
                ))))
            .andExpect(status().isOk())
            .andReturn();
        MockHttpSession adminSession = (MockHttpSession) adminLogin.getRequest().getSession(false);

        mockMvc.perform(post("/api/admin/flags/" + flag.getId() + "/review")
                .with(csrf())
                .session(adminSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"decision\":\"APPROVE\",\"note\":\"Verified legitimate fast typist\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.reviewStatus").value("APPROVED"));

        mockMvc.perform(get("/api/leaderboards?window=daily&mode=GENERAL&page=0&size=20"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content[0].username").value(user))
            .andExpect(jsonPath("$.content[0].wpm").value(130.0));

        // Admin creates a new passage
        mockMvc.perform(post("/api/admin/passages")
                .with(csrf())
                .session(adminSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "title", "Admin Quote " + suffix,
                    "text", "Reliable systems validate every client message before updating shared state.",
                    "mode", "QUOTES",
                    "difficulty", "MEDIUM"
                ))))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.mode").value("QUOTES"));
    }
}
