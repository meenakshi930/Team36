package com.team.student.backend;

import com.team.student.authentication.AuthService;
import com.team.student.database.PassageMode;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.List;

@RestController
@RequestMapping("/api/rooms")
public class RoomController {

    private final RoomService roomService;

    public RoomController(RoomService roomService) {
        this.roomService = roomService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RoomResponse createRoom(@Valid @RequestBody(required = false) CreateRoomRequest request, Principal principal) {
        String username = AuthService.requireAuthenticatedUsername(principal);
        return roomService.createRoom(username, request);
    }

    @PostMapping("/{code}/join")
    public RoomResponse joinRoom(@PathVariable String code,
                                 @Valid @RequestBody(required = false) JoinRoomRequest request,
                                 Principal principal) {
        String username = AuthService.requireAuthenticatedUsername(principal);
        return roomService.joinRoom(code, username, request);
    }

    @PostMapping("/matchmaking")
    public RoomResponse matchmake(@Valid @RequestBody(required = false) MatchmakingRequest request, Principal principal) {
        String username = AuthService.requireAuthenticatedUsername(principal);
        return roomService.matchmake(username, request);
    }

    @GetMapping("/public")
    public List<RoomResponse> listPublicRooms(@RequestParam(required = false) PassageMode mode) {
        return roomService.listPublicRooms(mode);
    }

    @GetMapping("/{code}")
    public RoomResponse getRoom(@PathVariable String code, Principal principal) {
        String username = AuthService.requireAuthenticatedUsername(principal);
        return roomService.getRoom(code, username);
    }

    @PostMapping("/{code}/ready")
    public RoomResponse setReady(@PathVariable String code,
                                 @Valid @RequestBody ReadyRequest request,
                                 Principal principal) {
        String username = AuthService.requireAuthenticatedUsername(principal);
        return roomService.setReady(code, username, request.ready());
    }

    @PostMapping("/{code}/start")
    public RoomResponse startRace(@PathVariable String code, Principal principal) {
        String username = AuthService.requireAuthenticatedUsername(principal);
        return roomService.startCountdown(code, username);
    }

    @PostMapping("/{code}/leave")
    public RoomResponse leaveRoom(@PathVariable String code, Principal principal) {
        String username = AuthService.requireAuthenticatedUsername(principal);
        return roomService.leaveRoom(code, username);
    }
}
