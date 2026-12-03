package com.team.student.database;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(
    name = "suspicious_input_flag",
    indexes = {
        @Index(name = "idx_flag_status_created", columnList = "reviewStatus, createdAt"),
        @Index(name = "idx_flag_race_user", columnList = "raceId, username")
    }
)
public class SuspiciousInputFlag {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long raceId;

    @Column(length = 8)
    private String roomCode;

    @Column(nullable = false, length = 50)
    private String username;

    @Column(nullable = false, length = 60)
    private String category;

    @Column(nullable = false, length = 500)
    private String reason;

    @Column(length = 2000)
    private String metadata;

    @Column(nullable = false, length = 20)
    private String severity = "MEDIUM";

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private FlagReviewStatus reviewStatus = FlagReviewStatus.PENDING;

    @Column(length = 50)
    private String reviewedBy;

    @Column
    private Instant reviewedAt;

    @Column(length = 500)
    private String reviewNote;

    @Column(nullable = false)
    private Instant createdAt;

    protected SuspiciousInputFlag() {
    }

    public SuspiciousInputFlag(Long raceId, String roomCode, String username,
                               String category, String reason, String metadata, String severity) {
        this.raceId = raceId;
        this.roomCode = roomCode;
        this.username = username;
        this.category = category;
        this.reason = reason;
        this.metadata = metadata;
        this.severity = severity == null ? "MEDIUM" : severity;
        this.reviewStatus = FlagReviewStatus.PENDING;
        this.createdAt = Instant.now();
    }

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
        if (reviewStatus == null) reviewStatus = FlagReviewStatus.PENDING;
    }

    public Long getId() { return id; }
    public Long getRaceId() { return raceId; }
    public String getRoomCode() { return roomCode; }
    public String getUsername() { return username; }
    public String getCategory() { return category; }
    public String getReason() { return reason; }
    public String getMetadata() { return metadata; }
    public String getSeverity() { return severity; }
    public FlagReviewStatus getReviewStatus() { return reviewStatus; }
    public void setReviewStatus(FlagReviewStatus reviewStatus) { this.reviewStatus = reviewStatus; }
    public String getReviewedBy() { return reviewedBy; }
    public void setReviewedBy(String reviewedBy) { this.reviewedBy = reviewedBy; }
    public Instant getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(Instant reviewedAt) { this.reviewedAt = reviewedAt; }
    public String getReviewNote() { return reviewNote; }
    public void setReviewNote(String reviewNote) { this.reviewNote = reviewNote; }
    public Instant getCreatedAt() { return createdAt; }
}
