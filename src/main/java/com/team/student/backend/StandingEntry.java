package com.team.student.backend;

public record StandingEntry(
    int position,
    String username,
    String displayName,
    double progressPercent,
    double wpm,
    double accuracy,
    boolean connected,
    boolean completed,
    boolean unfinished,
    boolean flagged,
    Long completionTimeMs
) {
}
