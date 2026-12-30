package com.handymanhub.pilot.dto;

import java.time.Instant;
import java.util.List;

/**
 * One version of a trade's practical-test list. frozenAt and frozenBy are null
 * for a draft. current: the trade's highest frozen version. testCount: tests
 * recorded under this list. taskCodesSha256: SHA-256 (hex) of the task codes,
 * sorted, one per line, UTF-8, for the deviations log. missingSafetyCritical: the
 * codes of the trade's safety-critical tasks that are not on it, at the time of
 * reading.
 */
public record PracticalTestListDto(Long id, Long tradeId, String tradeCode, int version,
                                   Instant createdAt, Long createdBy, Instant frozenAt, Long frozenBy,
                                   boolean current, long testCount, String taskCodesSha256,
                                   List<String> missingSafetyCritical, List<Task> tasks) {

    /** Easiest first, then by code. */
    public record Task(Long taskId, String code, String nameEn, String nameHi, int difficulty,
                       boolean safetyCritical) {}
}
