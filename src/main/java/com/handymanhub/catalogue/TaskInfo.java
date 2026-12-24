package com.handymanhub.catalogue;

/** A catalogue task as other modules see it. rubricJson may be null. */
public record TaskInfo(Long taskId, Long tradeId, String code, String nameEn, String nameHi,
                       int difficulty, boolean safetyCritical, String rubricJson) {}
