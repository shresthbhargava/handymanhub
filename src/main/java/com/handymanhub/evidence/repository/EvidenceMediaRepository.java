package com.handymanhub.evidence.repository;

import com.handymanhub.evidence.model.EvidenceMedia;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface EvidenceMediaRepository extends JpaRepository<EvidenceMedia, UUID> {

    long countByEvidenceId(UUID evidenceId);
}
