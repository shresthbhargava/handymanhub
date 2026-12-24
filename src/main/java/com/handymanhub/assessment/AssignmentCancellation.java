package com.handymanhub.assessment;

import com.handymanhub.assessment.model.AssessmentAssignment;
import com.handymanhub.assessment.model.AssignmentStatus;
import com.handymanhub.assessment.repository.AssessmentAssignmentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Calls off assessments that are no longer wanted. */
@Service
public class AssignmentCancellation {

    private final AssessmentAssignmentRepository assignments;

    public AssignmentCancellation(AssessmentAssignmentRepository assignments) {
        this.assignments = assignments;
    }

    /** Cancels these items' open assignments and returns how many there were. */
    @Transactional(propagation = Propagation.MANDATORY)
    public int cancelOpenFor(Collection<UUID> evidenceIds) {
        if (evidenceIds.isEmpty()) {
            return 0;
        }
        List<AssessmentAssignment> open = assignments.findByEvidenceIdInForUpdate(evidenceIds).stream()
                .filter(a -> a.getStatus() == AssignmentStatus.OPEN)
                .toList();
        open.forEach(AssessmentAssignment::cancel);
        return open.size();
    }
}
