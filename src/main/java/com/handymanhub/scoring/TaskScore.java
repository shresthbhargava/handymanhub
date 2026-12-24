package com.handymanhub.scoring;

import java.util.List;

/** A worker's score on one task, with the terms it was computed from. */
public record TaskScore(Long taskId, String code, int difficulty, boolean safetyCritical, double score,
                        double nEff, int countedEvidence, boolean levelShown, List<EvidenceTerm> terms) {}
