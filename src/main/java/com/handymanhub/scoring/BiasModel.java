package com.handymanhub.scoring;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * A mentor bias model (spec 4.6): each co-rating mentor's leniency, shrunk by
 * sample size. A rating is corrected by subtracting its mentor's shrunk
 * leniency, clamped to 1–5; a mentor not in the model is corrected by 0.
 * <p>
 * {@link #EMPTY} stands for "no run yet" and corrects nothing; nor does a run
 * with no mentors, though it is a run and has an id. runId and computedAt are
 * null for EMPTY and for a model that is not yet stored. Scores use the stored
 * values, which have exactly 4 decimal places.
 */
public record BiasModel(Long runId, String version, Instant computedAt, int itemsUsed,
                        List<MentorLeniency> mentors) {

    /** The method: mean deviation from the other raters, shrunk by n / (n + 5). */
    public static final String METHOD = "dev-shrink-1";
    public static final String NONE = "none";
    public static final BiasModel EMPTY = new BiasModel(null, NONE, null, 0, List.of());

    private static final BigDecimal MIN_RATING = BigDecimal.ONE;
    private static final BigDecimal MAX_RATING = BigDecimal.valueOf(5);

    public BiasModel {
        mentors = List.copyOf(mentors);
    }

    /** The mentor's shrunk leniency, or 0 for a mentor the model does not hold. */
    public BigDecimal shrunk(Long mentorProfileId) {
        return mentors.stream()
                .filter(m -> m.mentorProfileId().equals(mentorProfileId))
                .map(MentorLeniency::shrunk)
                .findFirst()
                .orElse(BigDecimal.ZERO);
    }

    /** clamp(rating − shrunk, 1, 5), exactly. */
    public BigDecimal corrected(Long mentorProfileId, int rating) {
        BigDecimal corrected = BigDecimal.valueOf(rating).subtract(shrunk(mentorProfileId));
        return corrected.max(MIN_RATING).min(MAX_RATING);
    }

    /** "none" with no run; otherwise the method and the run, as in "dev-shrink-1 run 12". */
    public String label() {
        return runId == null ? version : version + " run " + runId;
    }
}
