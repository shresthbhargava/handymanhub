package com.handymanhub.scoring.dto;

import java.math.BigDecimal;

/**
 * One flagged mentor–worker pair of the collusion report (spec 4.6), for the
 * admin only: it names the worker. A name is null if the account is gone.
 */
public record CollusionReportRowDto(Long mentorProfileId, String mentorName, Long workerProfileId,
                                    String workerName, int items, BigDecimal meanExcess) {}
