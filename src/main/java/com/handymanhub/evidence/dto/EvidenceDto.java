package com.handymanhub.evidence.dto;

import com.handymanhub.evidence.model.CaptureMode;
import com.handymanhub.evidence.model.Evidence;
import com.handymanhub.evidence.model.EvidenceStatus;

import java.time.Instant;
import java.util.UUID;

public record EvidenceDto(
        UUID id,
        Long workerProfileId,
        Long taskId,
        CaptureMode captureMode,
        Long capturedByUserId,
        EvidenceStatus status,
        Instant deviceCapturedAt,
        Instant serverReceivedAt,
        Instant submittedAt,
        String note) {

    public static EvidenceDto from(Evidence e) {
        return new EvidenceDto(e.getId(), e.getWorkerProfileId(), e.getTaskId(), e.getCaptureMode(),
                e.getCapturedByUserId(), e.getStatus(), e.getDeviceCapturedAt(), e.getServerReceivedAt(),
                e.getSubmittedAt(), e.getNote());
    }
}
