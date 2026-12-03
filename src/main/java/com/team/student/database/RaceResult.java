package com.team.student.database;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;

@Entity
@Table(
    name = "race_result",
    uniqueConstraints = {
        @UniqueConstraint(name = "uk_race_result_race_user", columnNames = {"race_id", "username"})
    },
    indexes = {
        @Index(name = "idx_race_result_leaderboard", columnList = "verified, passage_mode, submitted_at, wpm"),
        @Index(name = "idx_race_result_user_time", columnList = "username, submitted_at")
    }
)
public class RaceResult {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "race_id", nullable = false)
    private Long raceId;

    @Column(nullable = false, length = 50)
    private String username;

    @Column(nullable = false, length = 80)
    private String displayName;

    @Enumerated(EnumType.STRING)
    @Column(name = "passage_mode", nullable = false, length = 30)
    private PassageMode passageMode = PassageMode.GENERAL;

    @Column(nullable = false)
    private int totalChars;

    @Column(nullable = false)
    private int correctChars;

    @Column(nullable = false)
    private int incorrectChars;

    @Column(nullable = false)
    private int finalTypedLength;

    @Column(nullable = false)
    private double progressPercent;

    @Column(nullable = false)
    private double wpm;

    @Column(nullable = false)
    private double accuracy;

    @Column(nullable = false)
    private int position;

    @Column(nullable = false)
    private long completionTimeMs;

    @Column(nullable = false)
    private boolean completed;

    @Column(nullable = false)
    private boolean unfinished;

    @Column(nullable = false)
    private boolean flagged;

    @Column(nullable = false)
    private boolean disconnected;

    @Column(nullable = false)
    private boolean verified;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private FlagReviewStatus reviewStatus = FlagReviewStatus.NONE;

    @Column(name = "submitted_at", nullable = false)
    private Instant submittedAt;

    protected RaceResult() {
    }

    public RaceResult(Long raceId, String username, int totalChars, int correctChars,
                      double wpm, double accuracy, boolean flagged, boolean disconnected,
                      Instant submittedAt) {
        this(raceId, username, username, PassageMode.GENERAL, totalChars, correctChars,
            Math.max(0, totalChars - correctChars), correctChars, 100.0, wpm, accuracy, 1,
            0L, !disconnected, disconnected, flagged, disconnected,
            !flagged && !disconnected, flagged ? FlagReviewStatus.PENDING : FlagReviewStatus.NONE, submittedAt);
    }

    public RaceResult(Long raceId, String username, String displayName, PassageMode passageMode,
                      int totalChars, int correctChars, int incorrectChars, int finalTypedLength,
                      double progressPercent, double wpm, double accuracy, int position,
                      long completionTimeMs, boolean completed, boolean unfinished,
                      boolean flagged, boolean disconnected, boolean verified,
                      FlagReviewStatus reviewStatus, Instant submittedAt) {
        this.raceId = raceId;
        this.username = username;
        this.displayName = displayName != null ? displayName : username;
        this.passageMode = passageMode != null ? passageMode : PassageMode.GENERAL;
        this.totalChars = totalChars;
        this.correctChars = correctChars;
        this.incorrectChars = incorrectChars;
        this.finalTypedLength = finalTypedLength;
        this.progressPercent = progressPercent;
        this.wpm = wpm;
        this.accuracy = accuracy;
        this.position = position;
        this.completionTimeMs = completionTimeMs;
        this.completed = completed;
        this.unfinished = unfinished;
        this.flagged = flagged;
        this.disconnected = disconnected;
        this.verified = verified;
        this.reviewStatus = reviewStatus != null ? reviewStatus : FlagReviewStatus.NONE;
        this.submittedAt = submittedAt != null ? submittedAt : Instant.now();
    }

    public Long getId() { return id; }
    public Long getRaceId() { return raceId; }
    public String getUsername() { return username; }
    public String getDisplayName() { return displayName; }
    public PassageMode getPassageMode() { return passageMode; }
    public int getTotalChars() { return totalChars; }
    public int getCorrectChars() { return correctChars; }
    public int getIncorrectChars() { return incorrectChars; }
    public int getFinalTypedLength() { return finalTypedLength; }
    public double getProgressPercent() { return progressPercent; }
    public double getWpm() { return wpm; }
    public double getAccuracy() { return accuracy; }
    public int getPosition() { return position; }
    public void setPosition(int position) { this.position = position; }
    public long getCompletionTimeMs() { return completionTimeMs; }
    public boolean isCompleted() { return completed; }
    public boolean isUnfinished() { return unfinished; }
    public boolean isFlagged() { return flagged; }
    public void setFlagged(boolean flagged) { this.flagged = flagged; }
    public boolean isDisconnected() { return disconnected; }
    public boolean isVerified() { return verified; }
    public void setVerified(boolean verified) { this.verified = verified; }
    public FlagReviewStatus getReviewStatus() { return reviewStatus; }
    public void setReviewStatus(FlagReviewStatus reviewStatus) { this.reviewStatus = reviewStatus; }
    public Instant getSubmittedAt() { return submittedAt; }
}
