package com.handymanhub.scoring;

import java.math.BigDecimal;

/**
 * A mentor–worker pair the collusion check flags (spec 4.6): across {@code items}
 * of the worker's co-rated items, the mentor's rating exceeded the mean of the
 * other raters' ratings by meanExcess on average (4 decimal places). A prompt
 * to look, not a finding.
 */
public record CollusionFlag(Long mentorProfileId, Long workerProfileId, int items, BigDecimal meanExcess) {}
