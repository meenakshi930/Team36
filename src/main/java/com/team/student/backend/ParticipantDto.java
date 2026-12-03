package com.team.student.backend;

import java.time.Instant;
import java.util.List;

public record ParticipantDto(
    String username,
    String displayName,
    boolean host,
    boolean ready,
    boolean connected
) {
}
