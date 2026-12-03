package com.team.student.database;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface RaceResultRepository extends JpaRepository<RaceResult, Long> {
    boolean existsByRaceIdAndUsername(Long raceId, String username);
    Optional<RaceResult> findByRaceIdAndUsernameIgnoreCase(Long raceId, String username);
    List<RaceResult> findByRaceIdOrderByPositionAsc(Long raceId);
    List<RaceResult> findByUsernameIgnoreCaseOrderBySubmittedAtDesc(String username);
    List<RaceResult> findTop20ByFlaggedFalseOrderByWpmDesc();

    @Query("""
        SELECT r FROM RaceResult r
        WHERE r.verified = true
          AND r.flagged = false
          AND r.disconnected = false
          AND r.unfinished = false
          AND r.completed = true
          AND (:since IS NULL OR r.submittedAt >= :since)
          AND (:mode IS NULL OR r.passageMode = :mode)
        ORDER BY r.wpm DESC, r.accuracy DESC, r.completionTimeMs ASC, r.submittedAt ASC, r.id ASC
        """)
    Page<RaceResult> findLeaderboard(
        @Param("since") Instant since,
        @Param("mode") PassageMode mode,
        Pageable pageable
    );
}
