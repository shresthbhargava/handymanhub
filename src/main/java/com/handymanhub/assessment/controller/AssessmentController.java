package com.handymanhub.assessment.controller;

import com.handymanhub.assessment.dto.AssessmentDto;
import com.handymanhub.assessment.dto.AssessmentRequestDto;
import com.handymanhub.assessment.dto.QueueItemDto;
import com.handymanhub.assessment.service.AssessmentService;
import com.handymanhub.identity.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

// MENTOR only, by SecurityConfig; which items is checked in AssessmentService.
@Tag(name = "Assessment", description = "Mentor assignments and assessments")
@RestController
@RequestMapping("/api/v1")
public class AssessmentController {

    private final AssessmentService assessments;

    public AssessmentController(AssessmentService assessments) {
        this.assessments = assessments;
    }

    @Operation(summary = "The evidence waiting for the caller's assessment")
    @GetMapping("/assessments/queue")
    public List<QueueItemDto> queue(@AuthenticationPrincipal User actor) {
        return assessments.queue(actor);
    }

    @Operation(summary = "Assess evidence, or supersede the caller's own assessment")
    @PostMapping("/evidence/{id}/assessments")
    @ResponseStatus(HttpStatus.CREATED)
    public AssessmentDto record(@PathVariable UUID id,
                                @Valid @RequestBody AssessmentRequestDto request,
                                @AuthenticationPrincipal User actor) {
        return assessments.record(id, actor, request);
    }
}
