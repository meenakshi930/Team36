package com.team.student.backend;

import com.team.student.authentication.AuthService;
import jakarta.validation.Valid;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.stereotype.Controller;

import java.security.Principal;
import java.util.Map;

@Controller
public class RaceWebSocketController {

    private final RaceService raceService;

    public RaceWebSocketController(RaceService raceService) {
        this.raceService = raceService;
    }

    @MessageMapping("/races/{raceId}/input")
    public void input(@DestinationVariable Long raceId,
                      @Valid InputBatchMessage message,
                      Principal principal) {
        String username = AuthService.requireAuthenticatedUsername(principal);
        raceService.acceptInput(raceId, username, message);
    }

    @MessageExceptionHandler
    @SendToUser("/queue/errors")
    public Map<String, Object> handleWsException(Throwable ex) {
        return Map.of(
            "type", "ERROR",
            "message", ex.getMessage() != null ? ex.getMessage() : "WebSocket request rejected"
        );
    }
}
