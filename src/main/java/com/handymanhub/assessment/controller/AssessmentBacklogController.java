package com.handymanhub.assessment.controller;

import com.handymanhub.assessment.dto.AssessmentBacklogDto;
import com.handymanhub.assessment.service.AssignmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// ADMIN only, by SecurityConfig's /api/v1/admin/** rule.
@Tag(name = "Assessment", description = "Mentor assignments and assessments")
@RestController
@RequestMapping("/api/v1/admin")
public class AssessmentBacklogController {

    private final AssignmentService assignments;

    public AssessmentBacklogController(AssignmentService assignments) {
        this.assignments = assignments;
    }

    @Operation(summary = "Open, single-rater and unassigned assessments")
    @GetMapping("/assessment-backlog")
    public AssessmentBacklogDto backlog() {
        return assignments.backlog();
    }
}
