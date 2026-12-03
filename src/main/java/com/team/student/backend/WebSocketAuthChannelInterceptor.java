package com.team.student.backend;

import com.team.student.database.Race;
import com.team.student.database.RaceRepository;
import com.team.student.database.RoomParticipantRepository;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.security.Principal;

@Component
public class WebSocketAuthChannelInterceptor implements ChannelInterceptor {

    private final WebSocketSessionRegistry sessionRegistry;
    private final RoomParticipantRepository participantRepository;
    private final RaceRepository raceRepository;

    public WebSocketAuthChannelInterceptor(WebSocketSessionRegistry sessionRegistry,
                                           RoomParticipantRepository participantRepository,
                                           RaceRepository raceRepository) {
        this.sessionRegistry = sessionRegistry;
        this.participantRepository = participantRepository;
        this.raceRepository = raceRepository;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }

        StompCommand command = accessor.getCommand();
        Principal user = accessor.getUser();

        if (command == StompCommand.CONNECT) {
            requireAuthenticated(user);
            sessionRegistry.registerSession(accessor.getSessionId(), user.getName());
        } else if (command == StompCommand.SUBSCRIBE) {
            requireAuthenticated(user);
            String destination = accessor.getDestination();
            if (destination == null || destination.isBlank()) {
                throw new AccessDeniedException("Subscription destination is required");
            }

            String roomCode = null;
            Long raceId = null;

            if (destination.startsWith("/topic/rooms/")) {
                roomCode = destination.substring("/topic/rooms/".length()).trim();
                if (!isAdmin(user) && !participantRepository.existsByRoomCodeIgnoreCaseAndUsernameIgnoreCase(roomCode, user.getName())) {
                    throw new AccessDeniedException("Not authorized to subscribe to room " + roomCode);
                }
            } else if (destination.startsWith("/topic/races/")) {
                String rawRaceId = destination.substring("/topic/races/".length()).trim();
                try {
                    raceId = Long.parseLong(rawRaceId);
                } catch (NumberFormatException ex) {
                    throw new AccessDeniedException("Invalid race subscription destination");
                }
                Race race = raceRepository.findById(raceId)
                    .orElseThrow(() -> new AccessDeniedException("Race not found"));
                roomCode = race.getRoomCode();
                if (!isAdmin(user) && !participantRepository.existsByRoomCodeIgnoreCaseAndUsernameIgnoreCase(roomCode, user.getName())) {
                    throw new AccessDeniedException("Not authorized to subscribe to race " + raceId);
                }
            } else if (!destination.startsWith("/user/queue/")) {
                throw new AccessDeniedException("Unauthorized subscription destination: " + destination);
            }

            boolean added = sessionRegistry.addSubscription(
                accessor.getSessionId(), accessor.getSubscriptionId(), destination, roomCode, raceId
            );
            if (!added) {
                // Prevent duplicate subscription frames on the same session
                return null;
            }
        } else if (command == StompCommand.UNSUBSCRIBE) {
            sessionRegistry.removeSubscription(accessor.getSessionId(), accessor.getSubscriptionId());
        } else if (command == StompCommand.SEND) {
            requireAuthenticated(user);
        }

        return message;
    }

    private void requireAuthenticated(Principal user) {
        if (user == null || user.getName() == null || user.getName().isBlank()
            || user instanceof AnonymousAuthenticationToken) {
            throw new AccessDeniedException("Authenticated session required for WebSocket access");
        }
    }

    private boolean isAdmin(Principal user) {
        if (user instanceof Authentication auth) {
            return auth.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        }
        return false;
    }
}
