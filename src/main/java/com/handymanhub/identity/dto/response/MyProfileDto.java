package com.handymanhub.identity.dto.response;

/** The caller's own profile. Fields that don't belong to their role are null. */
public record MyProfileDto(Long userId, String role, String name, Long workerProfileId,
                           String preferredLanguage, String district, Long mentorProfileId,
                           Long tradeId) {
}
