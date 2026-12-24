package com.handymanhub.evidence.repository;

import com.handymanhub.evidence.model.Evidence;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface EvidenceRepository extends JpaRepository<Evidence, UUID> {
}
