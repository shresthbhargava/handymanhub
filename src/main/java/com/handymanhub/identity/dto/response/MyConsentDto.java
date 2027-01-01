package com.handymanhub.identity.dto.response;

/** activeVersion is null for a worker with no active consent. */
public record MyConsentDto(String activeVersion, String currentVersion, boolean upToDate) {
}
