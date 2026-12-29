package com.handymanhub.scoring;

import java.util.List;

/**
 * A worker's score on one task, with the terms it was computed from. The terms
 * are admin-grade: each carries its rawRating. A caller showing them to anyone
 * but an admin must pass each through {@link EvidenceTerm#withoutRawRating()}.
 */
public record TaskScore(Long taskId, String code, int difficulty, boolean safetyCritical, double score,
                        double nEff, int countedEvidence, boolean levelShown, List<EvidenceTerm> terms) {}
