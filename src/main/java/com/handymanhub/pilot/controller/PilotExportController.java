package com.handymanhub.pilot.controller;

import com.handymanhub.identity.User;
import com.handymanhub.pilot.service.PilotExportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;

// Admin only, by SecurityConfig.
@Tag(name = "Pilot export", description = "Pseudonymised data for the pilot's research analysis")
@RestController
@RequestMapping("/api/v1/pilot/export")
public class PilotExportController {

    private final PilotExportService export;

    public PilotExportController(PilotExportService export) {
        this.export = export;
    }

    @Operation(summary = "Scores per worker and task, as CSV")
    @GetMapping("/competency.csv")
    public ResponseEntity<byte[]> competency(@AuthenticationPrincipal User admin) {
        return csv("competency.csv", export.competencyCsv(admin));
    }

    @Operation(summary = "Every rating, as CSV")
    @GetMapping("/ratings.csv")
    public ResponseEntity<byte[]> ratings(@AuthenticationPrincipal User admin) {
        return csv("ratings.csv", export.ratingsCsv(admin));
    }

    @Operation(summary = "The current mentor bias model run, as CSV")
    @GetMapping("/bias_model.csv")
    public ResponseEntity<byte[]> biasModel(@AuthenticationPrincipal User admin) {
        return csv("bias_model.csv", export.biasModelCsv(admin));
    }

    private static ResponseEntity<byte[]> csv(String file, String body) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, "text/csv; charset=UTF-8")
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + file + "\"")
                .body(body.getBytes(StandardCharsets.UTF_8));
    }
}
