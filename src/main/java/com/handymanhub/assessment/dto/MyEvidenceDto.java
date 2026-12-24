package com.handymanhub.assessment.dto;

import com.handymanhub.assessment.Decision;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A worker's own item. It names no mentor (so not the capturer either).
 * outcome is null until the item has settled.
 */
public record MyEvidenceDto(UUID id, Long taskId, String captureMode, String status,
                            Instant deviceCapturedAt, Instant serverReceivedAt, Instant submittedAt,
                            String note, Outcome outcome) {

    /** meanRating is over the APPROVED ratings, null if there are none. */
    public record Outcome(List<Decision> decisions, Double meanRating, List<String> comments) {}
}
