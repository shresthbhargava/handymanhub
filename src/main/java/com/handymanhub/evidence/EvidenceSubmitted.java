package com.handymanhub.evidence;

import java.time.Instant;
import java.util.UUID;

/**
 * Published once when a draft is submitted, inside the submit transaction: a
 * listener that fails undoes the submission. The supervisor may be null.
 */
public record EvidenceSubmitted(UUID evidenceId,
                                Long workerProfileId,
                                Long workerUserId,
                                Long taskId,
                                Long tradeId,
                                Long capturedByUserId,
                                Long supervisingMentorProfileId,
                                Instant submittedAt) {}
