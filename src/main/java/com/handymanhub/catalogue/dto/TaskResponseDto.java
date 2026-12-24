package com.handymanhub.catalogue.dto;

public record TaskResponseDto(Long id, String code, String nameEn, String nameHi,
                              Integer difficulty, Boolean safetyCritical, String nosCode,
                              String rubricJson) {}
