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
    name = "race",
    indexes = {
        @Index(name = "idx_race_room_code", columnList = "roomCode"),
        @Index(name = "idx_race_status", columnList = "status")
    }
)
public class Race {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 8)
    private String roomCode;

    @Column
    private Long passageId;

    @Column(length = 150)
    private String passageTitle;

    @Enumerated(EnumType.STRING)
    @Column(length = 30)
    private PassageMode passageMode;

    @Column(nullable = false, length = 4000)
    private String passageText;

    @Column
    private Instant startsAt;

    @Column
    private Instant endsAt;

    @Column
    private Instant completedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RaceStatus status;

    @Column(nullable = false)
    private Instant createdAt;

    protected Race() {
    }

    public Race(String roomCode, String passageText, Instant startsAt, Instant endsAt) {
        this(roomCode, null, "Passage", PassageMode.GENERAL, passageText, startsAt, endsAt, RaceStatus.COUNTDOWN);
    }

    public Race(String roomCode, Passage passage, RaceStatus status) {
        this(
            roomCode,
            passage.getId(),
            passage.getTitle(),
            passage.getMode(),
            passage.getText(),
            null,
            null,
            status
        );
    }

    public Race(String roomCode, Long passageId, String passageTitle, PassageMode passageMode,
                String passageText, Instant startsAt, Instant endsAt, RaceStatus status) {
        this.roomCode = roomCode;
        this.passageId = passageId;
        this.passageTitle = passageTitle;
        this.passageMode = passageMode;
        this.passageText = passageText;
        this.startsAt = startsAt;
        this.endsAt = endsAt;
        this.status = status == null ? RaceStatus.WAITING : status;
        this.createdAt = Instant.now();
    }

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
        if (status == null) status = RaceStatus.WAITING;
    }

    public Long getId() { return id; }
    public String getRoomCode() { return roomCode; }
    public Long getPassageId() { return passageId; }
    public String getPassageTitle() { return passageTitle; }
    public PassageMode getPassageMode() { return passageMode; }
    public String getPassageText() { return passageText; }
    public Instant getStartsAt() { return startsAt; }
    public void setStartsAt(Instant startsAt) { this.startsAt = startsAt; }
    public Instant getEndsAt() { return endsAt; }
    public void setEndsAt(Instant endsAt) { this.endsAt = endsAt; }
    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }
    public RaceStatus getStatus() { return status; }
    public void setStatus(RaceStatus status) { this.status = status; }
    public Instant getCreatedAt() { return createdAt; }
}
