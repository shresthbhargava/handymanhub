package com.handymanhub.scoring;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.UUID;

/**
 * What one counted item adds to a task's score; rating and confidence are scaled
 * to 0–1. rating is bias-corrected (spec 4.6); rawRating is the same mean before
 * correction. Only admins may see rawRating: on an item with one rater the gap
 * would tell a worker that mentor's leniency. {@link #withoutRawRating()} is the
 * term for everyone else.
 */
public record EvidenceTerm(UUID evidenceId, double ageDays, double recency, double confidence,
                           double weight, double rating,
                           @JsonInclude(JsonInclude.Include.NON_NULL) Double rawRating) {

    public EvidenceTerm withoutRawRating() {
        return new EvidenceTerm(evidenceId, ageDays, recency, confidence, weight, rating, null);
    }
}
