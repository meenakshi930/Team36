package com.team.student;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.student.backend.InputBatchMessage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import org.springframework.web.socket.sockjs.client.SockJsClient;
import org.springframework.web.socket.sockjs.client.WebSocketTransport;

import java.lang.reflect.Type;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class WebSocketMultiplayerIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private ObjectMapper objectMapper;

    private static final class ClientSession {
        final RestTemplate rest = new RestTemplate();
        String jsessionId;
        String xsrfToken;
        String username;
    }

    private ClientSession createAuthenticatedGuest(String nickname) throws Exception {
        ClientSession cs = new ClientSession();
        String baseUrl = "http://localhost:" + port;

        ResponseEntity<String> csrfRes = cs.rest.getForEntity(baseUrl + "/api/auth/csrf", String.class);
        extractCookies(csrfRes.getHeaders(), cs);
        JsonNode csrfJson = objectMapper.readTree(csrfRes.getBody());
        cs.xsrfToken = csrfJson.get("token").asText();

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.add("X-XSRF-TOKEN", cs.xsrfToken);
        if (cs.jsessionId != null) {
            headers.add(HttpHeaders.COOKIE, "JSESSIONID=" + cs.jsessionId + "; XSRF-TOKEN=" + cs.xsrfToken);
        } else {
            headers.add(HttpHeaders.COOKIE, "XSRF-TOKEN=" + cs.xsrfToken);
        }

        ResponseEntity<String> guestRes = cs.rest.exchange(
            baseUrl + "/api/auth/guest",
            HttpMethod.POST,
            new HttpEntity<>(Map.of("nickname", nickname), headers),
            String.class
        );
        extractCookies(guestRes.getHeaders(), cs);
        cs.username = objectMapper.readTree(guestRes.getBody()).get("username").asText();
        return cs;
    }

    private JsonNode postApi(ClientSession cs, String path, Object body) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.add("X-XSRF-TOKEN", cs.xsrfToken);
        headers.add(HttpHeaders.COOKIE, "JSESSIONID=" + cs.jsessionId + "; XSRF-TOKEN=" + cs.xsrfToken);
        ResponseEntity<String> res = cs.rest.exchange(
            "http://localhost:" + port + path,
            HttpMethod.POST,
            new HttpEntity<>(body, headers),
            String.class
        );
        return objectMapper.readTree(res.getBody());
    }

    private void extractCookies(HttpHeaders headers, ClientSession cs) {
        List<String> cookies = headers.get(HttpHeaders.SET_COOKIE);
        if (cookies == null) return;
        for (String c : cookies) {
            if (c.startsWith("JSESSIONID=")) {
                cs.jsessionId = c.substring("JSESSIONID=".length()).split(";")[0];
            } else if (c.startsWith("XSRF-TOKEN=")) {
                cs.xsrfToken = c.substring("XSRF-TOKEN=".length()).split(";")[0];
            }
        }
    }

    private StompSession connectSockJsStomp(ClientSession cs) throws Exception {
        WebSocketStompClient stompClient = new WebSocketStompClient(
            new SockJsClient(List.of(new WebSocketTransport(new StandardWebSocketClient())))
        );
        stompClient.setMessageConverter(new MappingJackson2MessageConverter());

        WebSocketHttpHeaders wsHeaders = new WebSocketHttpHeaders();
        wsHeaders.add(HttpHeaders.COOKIE, "JSESSIONID=" + cs.jsessionId + "; XSRF-TOKEN=" + cs.xsrfToken);

        return stompClient.connectAsync(
            "http://localhost:" + port + "/ws",
            wsHeaders,
            new StompSessionHandlerAdapter() {}
        ).get(10, TimeUnit.SECONDS);
    }

    @Test
    void twoClientsConnectViaSockJsReceiveSynchronizedStartTypeAndCompleteRace() throws Exception {
        ClientSession c1 = createAuthenticatedGuest("WsPlayer1");
        ClientSession c2 = createAuthenticatedGuest("WsPlayer2");

        JsonNode room1 = postApi(c1, "/api/rooms", Map.of("inviteOnly", true, "mode", "EASY"));
        String code = room1.get("roomCode").asText();
        long raceId = room1.get("raceId").asLong();

        postApi(c2, "/api/rooms/" + code + "/join", Map.of());

        StompSession s1 = connectSockJsStomp(c1);
        StompSession s2 = connectSockJsStomp(c2);

        BlockingQueue<JsonNode> c1RoomEvents = new LinkedBlockingQueue<>();
        BlockingQueue<JsonNode> c2RoomEvents = new LinkedBlockingQueue<>();
        BlockingQueue<JsonNode> c1RaceEvents = new LinkedBlockingQueue<>();

        StompFrameHandler roomHandler1 = jsonHandler(c1RoomEvents);
        StompFrameHandler roomHandler2 = jsonHandler(c2RoomEvents);
        StompFrameHandler raceHandler1 = jsonHandler(c1RaceEvents);

        s1.subscribe("/topic/rooms/" + code, roomHandler1);
        s2.subscribe("/topic/rooms/" + code, roomHandler2);
        s1.subscribe("/topic/races/" + raceId, raceHandler1);

        // Start synchronized 2-second test countdown
        postApi(c1, "/api/rooms/" + code + "/start", Map.of());

        String revealedText1 = awaitRaceStartedText(c1RoomEvents);
        String revealedText2 = awaitRaceStartedText(c2RoomEvents);
        assertThat(revealedText1).isNotBlank().isEqualTo(revealedText2);

        // Both clients type the passage in bounded batches (<128 chars)
        sendPassageInBatches(s1, raceId, c1.username, revealedText1);
        sendPassageInBatches(s2, raceId, c2.username, revealedText2);

        boolean sawFinished = false;
        long deadline = System.currentTimeMillis() + 8000;
        while (System.currentTimeMillis() < deadline) {
            JsonNode ev = c1RaceEvents.poll(500, TimeUnit.MILLISECONDS);
            if (ev != null && "RACE_FINISHED".equals(ev.path("type").asText())) {
                assertThat(ev.path("standings").size()).isEqualTo(2);
                sawFinished = true;
                break;
            }
        }
        assertThat(sawFinished).isTrue();

        s1.disconnect();
        s2.disconnect();
    }

    private void sendPassageInBatches(StompSession session, long raceId, String username, String passage) {
        long seq = 0;
        int offset = 0;
        while (offset < passage.length()) {
            int end = Math.min(passage.length(), offset + 32);
            String chunk = passage.substring(offset, end);
            boolean finished = end == passage.length();
            session.send("/app/races/" + raceId + "/input",
                new InputBatchMessage(username, offset, 0, chunk, seq++, finished));
            offset = end;
        }
    }

    private String awaitRaceStartedText(BlockingQueue<JsonNode> queue) throws Exception {
        long deadline = System.currentTimeMillis() + 8000;
        while (System.currentTimeMillis() < deadline) {
            JsonNode ev = queue.poll(500, TimeUnit.MILLISECONDS);
            if (ev != null && "RACE_STARTED".equals(ev.path("type").asText())) {
                return ev.get("text").asText();
            }
        }
        throw new AssertionError("Did not receive RACE_STARTED event within timeout");
    }

    private StompFrameHandler jsonHandler(BlockingQueue<JsonNode> queue) {
        return new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return byte[].class;
            }

            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                try {
                    queue.add(objectMapper.readTree((byte[]) payload));
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        };
    }
}
