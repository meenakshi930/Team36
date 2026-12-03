package com.team.student.database;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;

@Entity
@Table(
    name = "room_participant",
    uniqueConstraints = {
        @UniqueConstraint(name = "uk_room_participant_room_user", columnNames = {"room_id", "username"})
    },
    indexes = {
        @Index(name = "idx_room_participant_room", columnList = "room_id"),
        @Index(name = "idx_room_participant_username", columnList = "username")
    }
)
public class RoomParticipant {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "room_id", nullable = false)
    private Room room;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "racer_id", nullable = false)
    private Racer racer;

    @Column(nullable = false, length = 50)
    private String username;

    @Column(nullable = false, length = 80)
    private String displayName;

    @Column(nullable = false)
    private boolean host;

    @Column(nullable = false)
    private boolean ready;

    @Column(nullable = false)
    private boolean connected = true;

    @Column(nullable = false)
    private Instant joinedAt;

    @Column(nullable = false)
    private Instant lastSeenAt;

    protected RoomParticipant() {
    }

    public RoomParticipant(Room room, Racer racer, boolean host) {
        this.room = room;
        this.racer = racer;
        this.username = racer.getUsername();
        this.displayName = racer.getDisplayName();
        this.host = host;
        this.ready = false;
        this.connected = true;
        this.joinedAt = Instant.now();
        this.lastSeenAt = this.joinedAt;
    }

    @PrePersist
    void onCreate() {
        if (joinedAt == null) joinedAt = Instant.now();
        if (lastSeenAt == null) lastSeenAt = joinedAt;
    }

    public Long getId() { return id; }
    public Room getRoom() { return room; }
    public Racer getRacer() { return racer; }
    public String getUsername() { return username; }
    public String getDisplayName() { return displayName; }
    public boolean isHost() { return host; }
    public void setHost(boolean host) { this.host = host; }
    public boolean isReady() { return ready; }
    public void setReady(boolean ready) { this.ready = ready; }
    public boolean isConnected() { return connected; }
    public void setConnected(boolean connected) { this.connected = connected; }
    public Instant getJoinedAt() { return joinedAt; }
    public Instant getLastSeenAt() { return lastSeenAt; }
    public void setLastSeenAt(Instant lastSeenAt) { this.lastSeenAt = lastSeenAt; }
}
