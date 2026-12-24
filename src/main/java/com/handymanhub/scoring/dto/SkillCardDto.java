package com.handymanhub.scoring.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.handymanhub.scoring.EvidenceTerm;
import com.handymanhub.scoring.Level;

import java.util.List;

/** The skill card; the competency explanation is the same with each task's terms. */
public record SkillCardDto(String formulaVersion, List<Trade> trades) {

    public record Trade(String tradeCode, String nameEn, String nameHi, Level level, Double tradeScore,
                        boolean safetyCapped, int evidenceCount, List<Task> tasks) {}

    public record Task(String code, String nameEn, String nameHi, double score, double nEff, boolean levelShown,
                       @JsonInclude(JsonInclude.Include.NON_NULL) List<EvidenceTerm> terms) {}
}
