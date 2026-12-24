package com.handymanhub.scoring;

import java.util.List;

/**
 * A worker's standing in one trade. tasks holds those the worker has submitted
 * evidence for; evidenceCount is the number of items that counted.
 */
public record TradeCompetency(Long tradeId, String tradeCode, String nameEn, String nameHi, TradeLevel level,
                              int evidenceCount, List<TaskScore> tasks) {}
