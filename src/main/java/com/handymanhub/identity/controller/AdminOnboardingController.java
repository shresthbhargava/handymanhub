package com.handymanhub.identity.controller;

import com.handymanhub.identity.User;
import com.handymanhub.identity.dto.request.NewAssessorRequestDto;
import com.handymanhub.identity.dto.request.NewMentorRequestDto;
import com.handymanhub.identity.dto.request.NewWorkerRequestDto;
import com.handymanhub.identity.dto.request.PinResetRequestDto;
import com.handymanhub.identity.dto.request.SupervisorRequestDto;
import com.handymanhub.identity.dto.response.AssessorCreatedDto;
import com.handymanhub.identity.dto.response.MentorCreatedDto;
import com.handymanhub.identity.dto.response.WorkerCreatedDto;
import com.handymanhub.identity.service.OnboardingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

// ADMIN only, by SecurityConfig's /api/v1/admin/** rule.
@Tag(name = "Onboarding", description = "The pilot coordinator creates and maintains staff accounts")
@RestController
@RequestMapping("/api/v1/admin")
public class AdminOnboardingController {

    private final OnboardingService onboarding;

    public AdminOnboardingController(OnboardingService onboarding) {
        this.onboarding = onboarding;
    }

    @Operation(summary = "Create a mentor account")
    @PostMapping("/mentors")
    @ResponseStatus(HttpStatus.CREATED)
    public MentorCreatedDto mentor(@AuthenticationPrincipal User admin,
                                   @Valid @RequestBody NewMentorRequestDto request) {
        return onboarding.onboardMentor(admin, request);
    }

    @Operation(summary = "Create an assessor account")
    @PostMapping("/assessors")
    @ResponseStatus(HttpStatus.CREATED)
    public AssessorCreatedDto assessor(@AuthenticationPrincipal User admin,
                                       @Valid @RequestBody NewAssessorRequestDto request) {
        return onboarding.onboardAssessor(admin, request);
    }

    @Operation(summary = "Create a worker account",
            description = "Links an existing marketplace listing and records the worker's consent.")
    @PostMapping("/workers")
    @ResponseStatus(HttpStatus.CREATED)
    public WorkerCreatedDto worker(@AuthenticationPrincipal User admin,
                                   @Valid @RequestBody NewWorkerRequestDto request) {
        return onboarding.onboardWorker(admin, request);
    }

    @Operation(summary = "Change a worker's supervising mentor")
    @PutMapping("/workers/{workerProfileId}/supervisor")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void supervisor(@AuthenticationPrincipal User admin,
                           @PathVariable Long workerProfileId,
                           @Valid @RequestBody SupervisorRequestDto request) {
        onboarding.changeSupervisor(admin, workerProfileId, request.mentorProfileId());
    }

    @Operation(summary = "Reset a staff member's PIN",
            description = "Also clears a lockout and revokes their refresh tokens. Use it for a lost phone.")
    @PostMapping("/users/{userId}/pin")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPin(@AuthenticationPrincipal User admin,
                         @PathVariable Long userId,
                         @Valid @RequestBody PinResetRequestDto request) {
        onboarding.resetPin(admin, userId, request.pin());
    }
}
