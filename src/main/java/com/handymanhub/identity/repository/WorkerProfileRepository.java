package com.handymanhub.identity.repository;

import com.handymanhub.identity.model.WorkerProfile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface WorkerProfileRepository extends JpaRepository<WorkerProfile, Long> {
    Optional<WorkerProfile> findByUserId(Long userId);
    Optional<WorkerProfile> findByWorkerId(Long workerId);
    boolean existsByUserId(Long userId);
    boolean existsByWorkerId(Long workerId);
}
