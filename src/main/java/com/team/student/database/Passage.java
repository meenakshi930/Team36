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
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(
    name = "passage",
    indexes = {
        @Index(name = "idx_passage_mode_active", columnList = "mode, active")
    }
)
public class Passage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 150)
    private String title;

    @Column(nullable = false, length = 4000)
    private String text;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private PassageMode mode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DifficultyLevel difficulty;

    @Column(nullable = false)
    private int length;

    @Column(nullable = false)
    private boolean active = true;

    @Column(nullable = false)
    private Instant createdAt;

    @Column
    private Instant updatedAt;

    protected Passage() {
    }

    public Passage(String title, String text, PassageMode mode) {
        this(title, text, mode, inferDifficulty(mode), true);
    }

    public Passage(String title, String text, PassageMode mode, DifficultyLevel difficulty, boolean active) {
        this.title = title;
        this.text = text;
        this.mode = mode;
        this.difficulty = difficulty != null ? difficulty : inferDifficulty(mode);
        this.length = text != null ? text.length() : 0;
        this.active = active;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    private static DifficultyLevel inferDifficulty(PassageMode mode) {
        if (mode == null) return DifficultyLevel.MEDIUM;
        return switch (mode) {
            case EASY, PRACTICE -> DifficultyLevel.EASY;
            case HARD, TECHNICAL, PROGRAMMING -> DifficultyLevel.HARD;
            case GENERAL, MEDIUM, QUOTES -> DifficultyLevel.MEDIUM;
        };
    }

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
        if (updatedAt == null) updatedAt = createdAt;
        if (difficulty == null) difficulty = inferDifficulty(mode);
        this.length = text != null ? text.length() : 0;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
        this.length = text != null ? text.length() : 0;
    }

    public Long getId() { return id; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getText() { return text; }
    public void setText(String text) {
        this.text = text;
        this.length = text != null ? text.length() : 0;
    }
    public PassageMode getMode() { return mode; }
    public void setMode(PassageMode mode) { this.mode = mode; }
    public DifficultyLevel getDifficulty() { return difficulty; }
    public void setDifficulty(DifficultyLevel difficulty) { this.difficulty = difficulty; }
    public int getLength() { return length; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
