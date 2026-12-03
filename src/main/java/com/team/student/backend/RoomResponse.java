package com.team.student.backend;

import java.util.List;

public record RoomResponse(
    String roomCode,
    boolean inviteOnly,
    String hostUsername,
    String status,
    Long raceId,
    String raceStatus,
    String passageTitle,
    String passageMode,
    int passageLength,
    int maxPlayers,
    int minPlayers,
    int participantCount,
    String startsAt,
    String endsAt,
    List<ParticipantDto> participants
) {
}
