package com.handymanhub.identity;

/** What other modules may know about a worker's profile. The supervisor may be null. */
public record WorkerRef(Long workerProfileId, Long userId, Long workerListingId,
                        Long supervisingMentorProfileId) {}
