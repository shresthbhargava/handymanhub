package com.handymanhub.scoring.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.handymanhub.scoring.EvidenceTerm;
import com.handymanhub.scoring.Level;

import java.util.List;

/**
 * The skill card; the competency explanation is the same with each task's terms.
 * experimental tells clients not to present a score or level as a certification.
 */
public record SkillCardDto(String formulaVersion, boolean experimental, List<Trade> trades) {

    public record Trade(String tradeCode, String nameEn, String nameHi, Level level, Double tradeScore,
                        boolean safetyCapped, int evidenceCount, List<Task> tasks) {}

    public record Task(String code, String nameEn, String nameHi, double score, double nEff, boolean levelShown,
                       @JsonInclude(JsonInclude.Include.NON_NULL) List<EvidenceTerm> terms) {}
}
