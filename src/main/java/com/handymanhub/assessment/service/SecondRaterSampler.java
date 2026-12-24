package com.handymanhub.assessment.service;

import java.util.UUID;

/** Decides which unsupervised items get a second rater for audit. */
public interface SecondRaterSampler {

    boolean sampleForAudit(UUID evidenceId);
}
