package com.team.student.backend;

import com.team.student.database.Race;
import com.team.student.database.RaceRepository;
import com.team.student.database.RaceStatus;
import com.team.student.database.Room;
import com.team.student.database.RoomParticipant;
import com.team.student.database.RoomParticipantRepository;
import com.team.student.database.RoomStatus;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;
import org.springframework.web.socket.messaging.SessionSubscribeEvent;

import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

@Component
public class WebSocketEventListener {

    private final WebSocketSessionRegistry sessionRegistry;
    private final RoomParticipantRepository participantRepository;
    private final RaceRepository raceRepository;
    private final RaceService raceService;
    private final RoomService roomService;
    private final SimpMessagingTemplate messagingTemplate;

    public WebSocketEventListener(WebSocketSessionRegistry sessionRegistry,
                                  RoomParticipantRepository participantRepository,
                                  RaceRepository raceRepository,
                                  RaceService raceService,
                                  RoomService roomService,
                                  SimpMessagingTemplate messagingTemplate) {
        this.sessionRegistry = sessionRegistry;
        this.participantRepository = participantRepository;
        this.raceRepository = raceRepository;
        this.raceService = raceService;
        this.roomService = roomService;
        this.messagingTemplate = messagingTemplate;
    }

    @EventListener
    @Transactional
    public void handleSessionSubscribe(SessionSubscribeEvent event) {
        StompHeaderAccessor accessor = StompHeaderAccessor.wrap(event.getMessage());
        Principal user = accessor.getUser();
        String destination = accessor.getDestination();
        if (user == null || destination == null) return;

        String username = user.getName();
        if (destination.startsWith("/topic/rooms/")) {
            String code = destination.substring("/topic/rooms/".length()).trim();
            participantRepository.findByRoomCodeIgnoreCaseAndUsernameIgnoreCase(code, username).ifPresent(p -> {
                if (!p.isConnected()) {
                    p.setConnected(true);
                    p.setLastSeenAt(Instant.now());
                    participantRepository.save(p);
                    Room room = p.getRoom();
                    Race race = raceRepository.findTopByRoomCodeIgnoreCaseOrderByIdDesc(room.getCode()).orElse(null);
                    List<RoomParticipant> all = participantRepository.findByRoomIdOrderByJoinedAtAsc(room.getId());
                    messagingTemplate.convertAndSend("/topic/rooms/" + room.getCode(), Map.of(
                        "type", "ROOM_UPDATE",
                        "room", roomService.toRoomResponse(room, race, all)
                    ));
                    if (race != null && (race.getStatus() == RaceStatus.COUNTDOWN || race.getStatus() == RaceStatus.RUNNING)) {
                        raceService.handlePlayerReconnected(race.getId(), username);
                    }
                }
            });
        } else if (destination.startsWith("/topic/races/")) {
            try {
                Long raceId = Long.parseLong(destination.substring("/topic/races/".length()).trim());
                raceService.handlePlayerReconnected(raceId, username);
            } catch (NumberFormatException ignored) {
            }
        }
    }

    @EventListener
    @Transactional
    public void handleSessionDisconnect(SessionDisconnectEvent event) {
        WebSocketSessionRegistry.SessionRecord removed = sessionRegistry.unregisterSession(event.getSessionId());
        if (removed == null) return;

        String username = removed.getUsername();
        if (sessionRegistry.hasActiveSession(username)) {
            return;
        }

        List<RoomParticipant> activeMemberships = participantRepository.findActiveByUsername(
            username, List.of(RoomStatus.WAITING, RoomStatus.COUNTDOWN, RoomStatus.RACING)
        );

        for (RoomParticipant participant : activeMemberships) {
            participant.setConnected(false);
            participant.setLastSeenAt(Instant.now());
            participantRepository.save(participant);

            Room room = participant.getRoom();
            Race race = raceRepository.findTopByRoomCodeIgnoreCaseOrderByIdDesc(room.getCode()).orElse(null);
            List<RoomParticipant> all = participantRepository.findByRoomIdOrderByJoinedAtAsc(room.getId());

            messagingTemplate.convertAndSend("/topic/rooms/" + room.getCode(), Map.of(
                "type", "ROOM_UPDATE",
                "room", roomService.toRoomResponse(room, race, all)
            ));

            if (race != null && (race.getStatus() == RaceStatus.COUNTDOWN || race.getStatus() == RaceStatus.RUNNING)) {
                raceService.handlePlayerDisconnected(race.getId(), username);
            }
        }
    }
}
