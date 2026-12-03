package com.team.student.backend;

import com.team.student.database.PassageMode;

public record CreateRoomRequest(
    String username,
    boolean inviteOnly,
    PassageMode mode
) {
}
