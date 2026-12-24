package com.handymanhub.scoring;

import java.util.UUID;

/** What one counted item adds to a task's score; rating and confidence are scaled to 0–1. */
public record EvidenceTerm(UUID evidenceId, double ageDays, double recency, double confidence,
                           double weight, double rating) {}
