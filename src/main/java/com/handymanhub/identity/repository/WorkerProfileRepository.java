package com.handymanhub.identity.repository;

import com.handymanhub.identity.model.WorkerProfile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface WorkerProfileRepository extends JpaRepository<WorkerProfile, Long> {
    Optional<WorkerProfile> findByUserId(Long userId);
    Optional<WorkerProfile> findByWorkerId(Long workerId);
    boolean existsByUserId(Long userId);
    boolean existsByWorkerId(Long workerId);

    @Query("SELECT p.workerId FROM WorkerProfile p")
    List<Long> findAllWorkerIds();

    @Query("SELECT p FROM WorkerProfile p, User u WHERE u.id = p.userId AND u.withdrawnAt IS NULL")
    List<WorkerProfile> findAllNotWithdrawn();
}
