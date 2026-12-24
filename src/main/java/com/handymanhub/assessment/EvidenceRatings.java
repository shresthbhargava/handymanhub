package com.handymanhub.assessment;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Where one evidence item stands. assignedRaters counts the assignments that are
 * not cancelled; latestPerRater holds each of those raters' live assessment, if
 * they have given one.
 */
public record EvidenceRatings(int assignedRaters, List<RaterAssessment> latestPerRater) {

    private static final Duration SETTLES_AFTER = Duration.ofDays(7);

    /**
     * Whether the item's outcome may be used: every assigned rater has assessed
     * it, or 7 days have passed since submission. An item with no rater yet
     * settles only by time.
     */
    public boolean isSettled(Instant submittedAt, Instant now) {
        boolean allAssessed = assignedRaters > 0 && latestPerRater.size() >= assignedRaters;
        return allAssessed || !now.isBefore(submittedAt.plus(SETTLES_AFTER));
    }
}
