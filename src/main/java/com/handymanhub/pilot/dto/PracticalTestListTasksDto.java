package com.handymanhub.pilot.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/** A draft list's tasks, replacing the ones it had. A task named twice is on it once. */
public record PracticalTestListTasksDto(@NotNull @Size(max = MAX_TASKS) List<@NotNull Long> taskIds) {
    public static final int MAX_TASKS = 200;
}
