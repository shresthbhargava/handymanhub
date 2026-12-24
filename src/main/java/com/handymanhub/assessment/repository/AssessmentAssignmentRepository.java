package com.handymanhub.assessment.repository;

import com.handymanhub.assessment.model.AssessmentAssignment;
import com.handymanhub.assessment.model.AssignmentStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface AssessmentAssignmentRepository extends JpaRepository<AssessmentAssignment, Long> {

    List<AssessmentAssignment> findByEvidenceId(UUID evidenceId);

    long countByMentorProfileIdAndStatus(Long mentorProfileId, AssignmentStatus status);

    List<AssessmentAssignment> findByStatusOrderByDueAtAscIdAsc(AssignmentStatus status);

    @Query("SELECT DISTINCT a.evidenceId FROM AssessmentAssignment a")
    List<UUID> findAssignedEvidenceIds();

    /** Evidence with exactly one assignment row, whatever its status. */
    @Query("SELECT a.evidenceId FROM AssessmentAssignment a GROUP BY a.evidenceId HAVING COUNT(a) = 1")
    List<UUID> findSingleRaterEvidenceIds();
}
