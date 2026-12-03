package com.team.student.database;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface SuspiciousInputFlagRepository extends JpaRepository<SuspiciousInputFlag, Long> {
    List<SuspiciousInputFlag> findByRaceIdAndUsernameIgnoreCase(Long raceId, String username);
    long countByReviewStatus(FlagReviewStatus status);
    boolean existsByRaceIdAndUsernameIgnoreCaseAndReviewStatusIn(
        Long raceId, String username, List<FlagReviewStatus> statuses);

    @Query("""
        SELECT f FROM SuspiciousInputFlag f
        WHERE (:status IS NULL OR f.reviewStatus = :status)
          AND (:category IS NULL OR UPPER(f.category) = UPPER(:category))
          AND (:username IS NULL OR LOWER(f.username) LIKE LOWER(CONCAT('%', :username, '%')))
        ORDER BY f.createdAt DESC, f.id DESC
        """)
    Page<SuspiciousInputFlag> searchFlags(
        @Param("status") FlagReviewStatus status,
        @Param("category") String category,
        @Param("username") String username,
        Pageable pageable
    );
}
