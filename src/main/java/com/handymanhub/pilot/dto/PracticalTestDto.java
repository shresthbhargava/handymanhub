package com.handymanhub.pilot.dto;

import java.time.Instant;

/** listId is null only for a test recorded before practical-test lists existed (V28). */
public record PracticalTestDto(Long id, Long workerProfileId, Long taskId, Long listId, Long assessorUserId,
                               int score, Instant conductedAt, String notes, Instant createdAt) {}
