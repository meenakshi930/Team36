package com.team.student.backend;

public record InputAckResponse(
    Long raceId,
    boolean accepted,
    long clientSequence,
    long nextSequence,
    int reconstructedLength,
    String reconstructedText,
    boolean resyncRequired,
    String reason,
    double wpm,
    double accuracy,
    double progressPercent,
    int totalAttempts,
    int correctAttempts,
    int incorrectAttempts,
    boolean completed,
    boolean flagged
) {
}
