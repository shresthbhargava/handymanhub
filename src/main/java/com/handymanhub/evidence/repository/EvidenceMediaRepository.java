package com.handymanhub.evidence.repository;

import com.handymanhub.evidence.model.EvidenceMedia;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface EvidenceMediaRepository extends JpaRepository<EvidenceMedia, UUID> {

    long countByEvidenceId(UUID evidenceId);

    List<EvidenceMedia> findByEvidenceIdOrderByCreatedAtAscIdAsc(UUID evidenceId);

    /** Whether a verified photo with this hash belongs to any other worker's evidence. */
    @Query("""
            SELECT COUNT(m) > 0 FROM EvidenceMedia m, Evidence e
            WHERE e.id = m.evidenceId AND m.sha256 = :sha256 AND m.status = :status
              AND e.workerProfileId <> :workerProfileId""")
    boolean existsForAnotherWorker(@Param("sha256") String sha256,
                                   @Param("status") EvidenceMedia.Status status,
                                   @Param("workerProfileId") Long workerProfileId);
}
