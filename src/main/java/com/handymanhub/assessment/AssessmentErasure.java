package com.handymanhub.assessment;

import com.handymanhub.assessment.repository.AssessmentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.UUID;

/** Removes what mentors wrote in their own words about a worker's evidence. */
@Service
public class AssessmentErasure {

    private final AssessmentRepository assessments;

    public AssessmentErasure(AssessmentRepository assessments) {
        this.assessments = assessments;
    }

    /** Erases comments and rubric notes; decisions, ratings and confidence stay. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void eraseFreeText(Collection<UUID> evidenceIds) {
        if (!evidenceIds.isEmpty()) {
            assessments.eraseFreeText(evidenceIds);
        }
    }
}
