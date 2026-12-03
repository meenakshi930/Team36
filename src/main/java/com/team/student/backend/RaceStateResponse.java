package com.team.student.backend;

import java.util.List;

public record RaceStateResponse(
    Long raceId,
    String roomCode,
    String raceStatus,
    String passageTitle,
    String passageMode,
    int passageLength,
    String text,
    String serverStartTime,
    String serverEndTime,
    long remainingSeconds,
    String reconstructedText,
    long nextSequence,
    double wpm,
    double accuracy,
    double progressPercent,
    int totalAttempts,
    int correctAttempts,
    int incorrectAttempts,
    boolean completed,
    boolean unfinished,
    boolean flagged,
    List<StandingEntry> standings
) {
}
