package com.handymanhub.scoring.controller;

import com.handymanhub.identity.User;
import com.handymanhub.scoring.dto.SkillCardDto;
import com.handymanhub.scoring.service.SkillCardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// Roles by SecurityConfig; whose competency is checked in SkillCardService.
@Tag(name = "Competency", description = "VCI scores, levels and how they were computed")
@RestController
@RequestMapping("/api/v1")
public class CompetencyController {

    private final SkillCardService skillCards;

    public CompetencyController(SkillCardService skillCards) {
        this.skillCards = skillCards;
    }

    @Operation(summary = "The caller's own skill card")
    @GetMapping("/me/skill-card")
    public SkillCardDto skillCard(@AuthenticationPrincipal User actor) {
        return skillCards.ownCard(actor);
    }

    @Operation(summary = "A worker's competency with every term of every score")
    @GetMapping("/workers/{workerListingId}/competency")
    public SkillCardDto competency(@PathVariable Long workerListingId, @AuthenticationPrincipal User actor) {
        return skillCards.explanation(workerListingId, actor);
    }
}
