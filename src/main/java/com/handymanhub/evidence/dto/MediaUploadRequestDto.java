package com.handymanhub.evidence.dto;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

// Type and size are checked in the service: for a mediaId already known, a
// different value is a conflict rather than an invalid request.
public record MediaUploadRequestDto(
        @NotNull UUID mediaId,
        @NotNull String contentType,
        @NotNull Long bytes) {}
