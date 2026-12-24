package com.handymanhub.identity.dto.response;

/** Enough to pick a worker from a list: no phone and no scores. */
public record PilotWorkerDto(Long workerProfileId, Long userId, Long workerListingId, String name,
                             String district, Long supervisingMentorProfileId) {
}
