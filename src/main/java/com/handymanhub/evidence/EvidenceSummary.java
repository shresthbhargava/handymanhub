package com.handymanhub.evidence;

import java.time.Instant;
import java.util.UUID;

/**
 * An evidence item as other modules see it. captureMode and status are the
 * enum names; deviceCapturedAt, submittedAt and note may be null.
 */
public record EvidenceSummary(UUID id, Long workerProfileId, Long taskId, String captureMode,
                              Long capturedByUserId, Instant deviceCapturedAt, Instant serverReceivedAt,
                              Instant submittedAt, String note, String status) {}
