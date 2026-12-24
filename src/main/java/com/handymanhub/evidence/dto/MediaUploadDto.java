package com.handymanhub.evidence.dto;

import java.net.URI;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** How to upload one photo: send its bytes to uploadUrl with this method and these headers. */
public record MediaUploadDto(
        UUID mediaId,
        URI uploadUrl,
        String method,
        Map<String, String> headers,
        Instant expiresAt) {}
