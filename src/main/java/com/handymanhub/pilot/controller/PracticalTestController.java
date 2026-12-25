package com.handymanhub.pilot.controller;

import com.handymanhub.identity.User;
import com.handymanhub.pilot.dto.PracticalTestDto;
import com.handymanhub.pilot.dto.PracticalTestRequestDto;
import com.handymanhub.pilot.service.PracticalTestService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

// Roles by SecurityConfig.
@Tag(name = "Practical tests", description = "Blinded assessor results, used to validate the VCI score")
@RestController
@RequestMapping("/api/v1/pilot/practical-tests")
public class PracticalTestController {

    private final PracticalTestService practicalTests;

    public PracticalTestController(PracticalTestService practicalTests) {
        this.practicalTests = practicalTests;
    }

    @Operation(summary = "Record a practical test result")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PracticalTestDto record(@Valid @RequestBody PracticalTestRequestDto request,
                                   @AuthenticationPrincipal User actor) {
        return practicalTests.record(actor, request);
    }

    // Optional to Spring so that leaving it out is a 400 and not the generic 500.
    @Operation(summary = "A worker's practical test results",
            description = "An assessor gets only the tests they recorded; the admin gets all of them.")
    @GetMapping
    public List<PracticalTestDto> list(@RequestParam(required = false) Long workerProfileId,
                                       @AuthenticationPrincipal User viewer) {
        if (workerProfileId == null) {
            throw new IllegalArgumentException("workerProfileId is required");
        }
        return practicalTests.ofWorker(viewer, workerProfileId);
    }
}
