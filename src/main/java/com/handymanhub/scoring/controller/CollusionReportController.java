package com.handymanhub.scoring.controller;

import com.handymanhub.scoring.dto.CollusionReportRowDto;
import com.handymanhub.scoring.service.CollusionReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

// ADMIN only, by SecurityConfig's /api/v1/admin/** rule: the rows name workers.
@Tag(name = "Collusion report", description = "Mentor-worker pairs whose ratings exceed the second raters'")
@RestController
@RequestMapping("/api/v1/admin/collusion-report")
public class CollusionReportController {

    private final CollusionReportService reports;

    public CollusionReportController(CollusionReportService reports) {
        this.reports = reports;
    }

    @Operation(summary = "Mentor-worker pairs to look at: a prompt to check, not a finding; nothing acts on it")
    @GetMapping
    public List<CollusionReportRowDto> report() {
        return reports.report();
    }
}
