package com.handymanhub.pilot.dto;

import java.time.Instant;

public record PracticalTestDto(Long id, Long workerProfileId, Long taskId, Long assessorUserId, int score,
                               Instant conductedAt, String notes, Instant createdAt) {}
