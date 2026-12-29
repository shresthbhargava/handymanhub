package com.handymanhub.scoring;

import java.math.BigDecimal;

/**
 * One mentor's row in a bias model (spec 4.6): leniency over coRatedItems items,
 * and that leniency shrunk by sample size. Both have 4 decimal places.
 */
public record MentorLeniency(Long mentorProfileId, BigDecimal leniency, int coRatedItems, BigDecimal shrunk) {}
