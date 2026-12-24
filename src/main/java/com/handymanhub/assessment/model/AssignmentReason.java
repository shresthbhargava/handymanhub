package com.handymanhub.assessment.model;

public enum AssignmentReason {
    PRIMARY,
    /** Added because the primary rater is the worker's own supervisor. */
    SECOND_RATER,
    /** Added by the random audit draw. */
    AUDIT
}
