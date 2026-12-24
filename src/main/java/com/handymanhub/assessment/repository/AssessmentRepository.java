package com.handymanhub.assessment.repository;

import com.handymanhub.assessment.model.Assessment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface AssessmentRepository extends JpaRepository<Assessment, Long> {

    /** The live assessments of these items: those no other row supersedes. Oldest first. */
    @Query("""
            SELECT a FROM Assessment a
            WHERE a.evidenceId IN :evidenceIds
              AND NOT EXISTS (SELECT 1 FROM Assessment n WHERE n.supersedesId = a.id)
            ORDER BY a.createdAt, a.id""")
    List<Assessment> findLive(@Param("evidenceIds") Collection<UUID> evidenceIds);
}
