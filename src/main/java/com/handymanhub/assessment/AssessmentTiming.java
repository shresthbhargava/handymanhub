package com.handymanhub.assessment;

import java.time.Instant;

/**
 * When one assessment was written, and when its mentor was assigned the item.
 * assignedAt is null only if the assignment row is gone. supersedes: the
 * assessment revises the mentor's earlier one.
 */
public record AssessmentTiming(Long mentorProfileId, Instant assignedAt, Instant assessedAt, boolean supersedes) {}
