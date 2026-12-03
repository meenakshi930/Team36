package com.team.student.database;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface RoomParticipantRepository extends JpaRepository<RoomParticipant, Long> {
    List<RoomParticipant> findByRoomIdOrderByJoinedAtAsc(Long roomId);
    List<RoomParticipant> findByRoomCodeIgnoreCaseOrderByJoinedAtAsc(String roomCode);
    Optional<RoomParticipant> findByRoomIdAndUsernameIgnoreCase(Long roomId, String username);
    Optional<RoomParticipant> findByRoomCodeIgnoreCaseAndUsernameIgnoreCase(String roomCode, String username);
    boolean existsByRoomIdAndUsernameIgnoreCase(Long roomId, String username);
    boolean existsByRoomCodeIgnoreCaseAndUsernameIgnoreCase(String roomCode, String username);
    long countByRoomId(Long roomId);

    @Query("SELECT rp FROM RoomParticipant rp JOIN FETCH rp.room r WHERE UPPER(rp.username) = UPPER(:username) AND r.status IN :statuses")
    List<RoomParticipant> findActiveByUsername(@Param("username") String username, @Param("statuses") List<RoomStatus> statuses);

    @Modifying
    void deleteByRoomIdAndUsernameIgnoreCase(Long roomId, String username);
}
