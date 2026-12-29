package com.handymanhub.scoring.dto;

import java.math.BigDecimal;

/**
 * One flagged mentor–worker pair of the collusion report (spec 4.6), for the
 * admin only: it names the worker. A name is null only if the profile or its
 * login cannot be found, which should not happen: a profile's user_id is NOT
 * NULL and a withdrawal keeps the user row (it erases the name to a
 * placeholder). The null is a fallback, not an expected state.
 */
public record CollusionReportRowDto(Long mentorProfileId, String mentorName, Long workerProfileId,
                                    String workerName, int items, BigDecimal meanExcess) {}
