package com.handymanhub.assessment.controller;

import com.handymanhub.assessment.dto.MyEvidenceDto;
import com.handymanhub.assessment.service.AssessmentService;
import com.handymanhub.identity.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

// Here rather than in the evidence module because it shows assessment outcomes,
// and evidence must not depend on assessment. WORKER only, by SecurityConfig.
@Tag(name = "Assessment", description = "Mentor assignments and assessments")
@RestController
@RequestMapping("/api/v1/me")
public class MyEvidenceController {

    private final AssessmentService assessments;

    public MyEvidenceController(AssessmentService assessments) {
        this.assessments = assessments;
    }

    @Operation(summary = "The caller's own evidence and its outcomes")
    @GetMapping("/evidence")
    public List<MyEvidenceDto> myEvidence(@AuthenticationPrincipal User actor) {
        return assessments.myEvidence(actor);
    }
}
