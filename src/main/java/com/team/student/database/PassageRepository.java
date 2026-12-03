package com.team.student.database;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PassageRepository extends JpaRepository<Passage, Long> {
    List<Passage> findByMode(PassageMode mode);
    List<Passage> findByModeAndActiveTrue(PassageMode mode);
    List<Passage> findByActiveTrueOrderByModeAscTitleAsc();
    List<Passage> findAllByOrderByModeAscTitleAsc();
    boolean existsByTitleIgnoreCaseAndMode(String title, PassageMode mode);
    long countByActiveTrue();
}
