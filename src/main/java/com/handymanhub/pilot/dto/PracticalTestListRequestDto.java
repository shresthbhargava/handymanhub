package com.handymanhub.pilot.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/** A new draft list for a trade; taskIds may be left out for an empty one. */
public record PracticalTestListRequestDto(
        @NotNull Long tradeId,
        @Size(max = PracticalTestListTasksDto.MAX_TASKS) List<@NotNull Long> taskIds) {}
