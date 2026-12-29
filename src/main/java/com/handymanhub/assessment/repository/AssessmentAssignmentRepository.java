package com.handymanhub.assessment.repository;

import com.handymanhub.assessment.model.AssessmentAssignment;
import com.handymanhub.assessment.model.AssignmentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AssessmentAssignmentRepository extends JpaRepository<AssessmentAssignment, Long> {

    List<AssessmentAssignment> findByEvidenceId(UUID evidenceId);

    /** One mentor's assignment, write-locked until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM AssessmentAssignment a "
            + "WHERE a.evidenceId = :evidenceId AND a.mentorProfileId = :mentorProfileId")
    Optional<AssessmentAssignment> findForUpdate(@Param("evidenceId") UUID evidenceId,
                                                 @Param("mentorProfileId") Long mentorProfileId);

    List<AssessmentAssignment> findByEvidenceIdIn(Collection<UUID> evidenceIds);

    /** These items' assignments, write-locked until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM AssessmentAssignment a WHERE a.evidenceId IN :evidenceIds ORDER BY a.id")
    List<AssessmentAssignment> findByEvidenceIdInForUpdate(@Param("evidenceIds") Collection<UUID> evidenceIds);

    List<AssessmentAssignment> findByMentorProfileIdAndStatusOrderByDueAtAscIdAsc(Long mentorProfileId,
                                                                                  AssignmentStatus status);

    long countByMentorProfileIdAndStatus(Long mentorProfileId, AssignmentStatus status);

    List<AssessmentAssignment> findByStatusOrderByDueAtAscIdAsc(AssignmentStatus status);

    long countByStatus(AssignmentStatus status);

    long countByStatusAndDueAtBefore(AssignmentStatus status, Instant at);

    @Query("SELECT DISTINCT a.evidenceId FROM AssessmentAssignment a")
    List<UUID> findAssignedEvidenceIds();

    /**
     * Evidence that wanted a second rater (see AssessmentAssignment) but has
     * just one assignment that is not CANCELLED. The evidence's own status is
     * the caller's to check.
     */
    @Query("""
            SELECT a.evidenceId FROM AssessmentAssignment a
            WHERE a.status <> com.handymanhub.assessment.model.AssignmentStatus.CANCELLED
              AND a.evidenceId IN (SELECT w.evidenceId FROM AssessmentAssignment w WHERE w.secondRaterWanted = true)
            GROUP BY a.evidenceId
            HAVING COUNT(a) = 1""")
    List<UUID> findSecondRaterWantedButAlone();

    /** Evidence with exactly one assignment row, whatever its status. */
    @Query("SELECT a.evidenceId FROM AssessmentAssignment a GROUP BY a.evidenceId HAVING COUNT(a) = 1")
    List<UUID> findSingleRaterEvidenceIds();
}
