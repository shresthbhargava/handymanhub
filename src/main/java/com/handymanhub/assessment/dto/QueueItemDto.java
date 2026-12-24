package com.handymanhub.assessment.dto;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** One open assignment. It must never carry another rater's assessment. */
public record QueueItemDto(Long assignmentId, UUID evidenceId, Task task, String captureMode,
                           Instant deviceCapturedAt, Instant serverReceivedAt, String note,
                           Instant dueAt, boolean overdue, List<URI> photoUrls) {

    public record Task(String code, String nameEn, String nameHi, String rubricJson) {}
}
