package com.team.student.database;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface RaceRepository extends JpaRepository<Race, Long> {
    Optional<Race> findTopByRoomCodeIgnoreCaseOrderByIdDesc(String roomCode);
    List<Race> findByRoomCodeIgnoreCaseOrderByIdDesc(String roomCode);
    long countByStatusIn(Collection<RaceStatus> statuses);
    long countByStatus(RaceStatus status);
    List<Race> findTop50ByOrderByCreatedAtDesc();
}
