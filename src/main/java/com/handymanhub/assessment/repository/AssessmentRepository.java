package com.handymanhub.assessment.repository;

import com.handymanhub.assessment.model.Assessment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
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

    /** Assessments written in [from, to), live and superseded, oldest first. */
    @Query("""
            SELECT a FROM Assessment a
            WHERE a.createdAt >= :from AND a.createdAt < :to
            ORDER BY a.createdAt, a.id""")
    List<Assessment> findWrittenBetween(@Param("from") Instant from, @Param("to") Instant to);

    // The one change ever made to a written assessment, so a bulk update.
    @Modifying(flushAutomatically = true)
    @Query("UPDATE Assessment a SET a.comment = NULL, a.rubricScoresJson = NULL "
            + "WHERE a.evidenceId IN :evidenceIds")
    void eraseFreeText(@Param("evidenceIds") Collection<UUID> evidenceIds);
}
