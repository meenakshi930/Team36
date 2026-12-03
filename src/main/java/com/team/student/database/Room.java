package com.team.student.database;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;

@Entity
@Table(
    name = "room",
    indexes = {
        @Index(name = "idx_room_code", columnList = "code", unique = true),
        @Index(name = "idx_room_public_status", columnList = "inviteOnly, status")
    }
)
public class Room {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 8)
    private String code;

    @Column(nullable = false, length = 50)
    private String hostUsername;

    @Column(nullable = false)
    private boolean inviteOnly;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RoomStatus status;

    @ManyToOne(optional = false)
    @JoinColumn(name = "passage_id", nullable = false)
    private Passage passage;

    @Column(nullable = false)
    private int maxPlayers = 8;

    @Column(nullable = false)
    private Instant createdAt;

    @Version
    private Long version;

    protected Room() {
    }

    public Room(String code, String hostUsername, boolean inviteOnly, Passage passage) {
        this(code, hostUsername, inviteOnly, passage, 8);
    }

    public Room(String code, String hostUsername, boolean inviteOnly, Passage passage, int maxPlayers) {
        this.code = code;
        this.hostUsername = hostUsername;
        this.inviteOnly = inviteOnly;
        this.status = RoomStatus.WAITING;
        this.passage = passage;
        this.maxPlayers = maxPlayers;
        this.createdAt = Instant.now();
    }

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public String getCode() { return code; }
    public String getHostUsername() { return hostUsername; }
    public void setHostUsername(String hostUsername) { this.hostUsername = hostUsername; }
    public boolean isInviteOnly() { return inviteOnly; }
    public RoomStatus getStatus() { return status; }
    public void setStatus(RoomStatus status) { this.status = status; }
    public Passage getPassage() { return passage; }
    public void setPassage(Passage passage) { this.passage = passage; }
    public int getMaxPlayers() { return maxPlayers; }
    public Instant getCreatedAt() { return createdAt; }
    public Long getVersion() { return version; }
}
