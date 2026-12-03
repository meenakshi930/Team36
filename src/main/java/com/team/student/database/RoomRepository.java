package com.team.student.database;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface RoomRepository extends JpaRepository<Room, Long> {
    Optional<Room> findByCodeIgnoreCase(String code);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Room r WHERE UPPER(r.code) = UPPER(:code)")
    Optional<Room> findByCodeForUpdate(@Param("code") String code);

    List<Room> findByInviteOnlyFalseAndStatusOrderByCreatedAtAsc(RoomStatus status);

    @Query("SELECT r FROM Room r WHERE r.inviteOnly = false AND r.status = :status AND r.passage.mode = :mode ORDER BY r.createdAt ASC")
    List<Room> findPublicRoomsByStatusAndMode(@Param("status") RoomStatus status, @Param("mode") PassageMode mode);

    long countByStatusIn(Collection<RoomStatus> statuses);

    List<Room> findTop50ByOrderByCreatedAtDesc();
}
