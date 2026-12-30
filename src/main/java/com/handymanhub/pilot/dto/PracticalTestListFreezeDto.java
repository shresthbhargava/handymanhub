package com.handymanhub.pilot.dto;

import jakarta.validation.constraints.Size;

/**
 * Freezing a list. confirm and reason are needed only when tests are already
 * recorded under the trade's current list: freezing the next version ends that
 * cohort.
 */
public record PracticalTestListFreezeDto(Boolean confirm, @Size(max = 500) String reason) {}
