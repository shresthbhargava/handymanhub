package com.handymanhub.identity.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Enough to pick a worker from a list: no phone and no scores. activeVersion,
 * the consent version they are on, is there for an admin only.
 */
public record PilotWorkerDto(Long workerProfileId, Long userId, Long workerListingId, String name,
                             String district, Long supervisingMentorProfileId,
                             @JsonInclude(JsonInclude.Include.NON_NULL) String activeVersion) {
}
