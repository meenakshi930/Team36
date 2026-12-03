package com.team.student;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.student.database.Racer;
import com.team.student.database.RacerRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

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
class AuthAndSecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private RacerRepository racerRepository;

    @Test
    void registrationHashesPasswordAndSupportsLoginAndLogout() throws Exception {
        MvcResult regResult = mockMvc.perform(post("/api/auth/register")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "username", "alice_racer",
                    "displayName", "Alice",
                    "password", "SecretPass123"
                ))))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.authenticated").value(true))
            .andExpect(jsonPath("$.username").value("alice_racer"))
            .andExpect(jsonPath("$.role").value("RACER"))
            .andExpect(jsonPath("$.passwordHash").doesNotExist())
            .andReturn();

        Racer saved = racerRepository.findByUsernameIgnoreCase("alice_racer").orElseThrow();
        assertThat(saved.getPasswordHash()).isNotBlank().isNotEqualTo("SecretPass123");
        assertThat(saved.getPasswordHash()).startsWith("$2");

        MockHttpSession session = (MockHttpSession) regResult.getRequest().getSession(false);
        assertThat(session).isNotNull();

        mockMvc.perform(get("/api/auth/me").session(session))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.username").value("alice_racer"));

        mockMvc.perform(post("/api/auth/logout").with(csrf()).session(session))
            .andExpect(status().isOk());

        mockMvc.perform(get("/api/auth/me").session(session))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.authenticated").value(false));

        // Login again with valid credentials
        mockMvc.perform(post("/api/auth/login")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "username", "alice_racer",
                    "password", "SecretPass123"
                ))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.role").value("RACER"));

        // Wrong password fails
        mockMvc.perform(post("/api/auth/login")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "username", "alice_racer",
                    "password", "WrongPass"
                ))))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void guestSessionAndRoleAuthorizationAndCsrfAreEnforced() throws Exception {
        // Missing CSRF token is rejected
        mockMvc.perform(post("/api/auth/guest")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isForbidden());

        // Unauthenticated cannot create rooms or access admin
        mockMvc.perform(post("/api/rooms")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"inviteOnly\":false,\"mode\":\"GENERAL\"}"))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/admin/overview"))
            .andExpect(status().isUnauthorized());

        // Guest session creation generates unique server-side identity
        MvcResult guestRes = mockMvc.perform(post("/api/auth/guest")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"nickname\":\"FlashGuest\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.role").value("GUEST"))
            .andExpect(jsonPath("$.guest").value(true))
            .andReturn();

        MockHttpSession guestSession = (MockHttpSession) guestRes.getRequest().getSession(false);

        // Guest cannot access admin routes or create passages
        mockMvc.perform(get("/api/admin/overview").session(guestSession))
            .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/passages")
                .with(csrf())
                .session(guestSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Hack\",\"text\":\"Trying to insert passage without admin role\",\"mode\":\"GENERAL\"}"))
            .andExpect(status().isForbidden());

        // Guest cannot impersonate another username on room creation
        mockMvc.perform(post("/api/rooms")
                .with(csrf())
                .session(guestSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"admin\",\"inviteOnly\":false,\"mode\":\"GENERAL\"}"))
            .andExpect(status().isForbidden());

        // Admin can login and access admin overview
        MvcResult adminRes = mockMvc.perform(post("/api/auth/login")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "username", "admin",
                    "password", "Admin@12345"
                ))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.role").value("ADMIN"))
            .andReturn();

        MockHttpSession adminSession = (MockHttpSession) adminRes.getRequest().getSession(false);
        mockMvc.perform(get("/api/admin/overview").session(adminSession))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalPassages").isNumber());
    }
}
