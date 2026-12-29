package com.handymanhub.scoring.controller;

import com.handymanhub.audit.AuditActor;
import com.handymanhub.identity.User;
import com.handymanhub.scoring.BiasModelService;
import com.handymanhub.scoring.dto.BiasModelDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// ADMIN only, by SecurityConfig's /api/v1/admin/** rule.
@Tag(name = "Bias model", description = "Mentor leniency and its correction of VCI ratings")
@RestController
@RequestMapping("/api/v1/admin/bias-model")
public class BiasModelController {

    private final BiasModelService biasModels;

    public BiasModelController(BiasModelService biasModels) {
        this.biasModels = biasModels;
    }

    @Operation(summary = "The current bias model: the latest run and each mentor's leniency")
    @GetMapping
    public BiasModelDto current() {
        return BiasModelDto.of(biasModels.current());
    }

    @Operation(summary = "Recompute the bias model now; the new run becomes the current model")
    @PostMapping("/recompute")
    public BiasModelDto recompute(@AuthenticationPrincipal User admin) {
        return BiasModelDto.of(biasModels.recompute(new AuditActor(admin.getId(), admin.getRole().name())));
    }
}
