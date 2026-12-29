package com.handymanhub.pilot.controller;

import com.handymanhub.pilot.dto.OpsReportDto;
import com.handymanhub.pilot.service.OpsReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// ADMIN only, by SecurityConfig's /api/v1/admin/** rule.
@Tag(name = "Pilot operations", description = "The coordinator's weekly operations report")
@RestController
@RequestMapping("/api/v1/admin")
public class OpsReportController {

    private final OpsReportService reports;

    public OpsReportController(OpsReportService reports) {
        this.reports = reports;
    }

    // days is checked by the service: @Min/@Max would surface as a 500.
    @Operation(summary = "Evidence, assessments, backlog and turnaround over the last 1 to 90 days")
    @GetMapping("/ops-report")
    public OpsReportDto report(@RequestParam(defaultValue = "7") int days) {
        return reports.report(days);
    }
}
