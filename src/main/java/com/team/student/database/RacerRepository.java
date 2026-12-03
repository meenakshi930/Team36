package com.team.student.database;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface RacerRepository extends JpaRepository<Racer, Long> {
    Optional<Racer> findByUsername(String username);
    Optional<Racer> findByUsernameIgnoreCase(String username);
    boolean existsByUsernameIgnoreCase(String username);
    long countByGuestFalse();
    long countByGuestTrue();
    List<Racer> findAllByOrderByCreatedAtDesc();
}
