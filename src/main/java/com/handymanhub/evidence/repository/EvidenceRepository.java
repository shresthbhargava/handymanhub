package com.handymanhub.evidence.repository;

import com.handymanhub.evidence.model.Evidence;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

import java.util.UUID;

public interface EvidenceRepository extends JpaRepository<Evidence, UUID> {

    /** Reads the row and holds a write lock on it until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM Evidence e WHERE e.id = :id")
    Optional<Evidence> findByIdForUpdate(@Param("id") UUID id);
}
