package com.handymanhub.marketplace.controller;

import com.handymanhub.identity.User;
import com.handymanhub.marketplace.dto.request.ProblemReportRequestDto;
import com.handymanhub.marketplace.dto.request.ProblemStatusRequestDto;
import com.handymanhub.marketplace.dto.response.AdminProblemReportDto;
import com.handymanhub.marketplace.dto.response.MyProblemReportDto;
import com.handymanhub.marketplace.model.ProblemReport.Status;
import com.handymanhub.marketplace.service.ProblemReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

// /me/problems is customers only, /admin/problems admins only (SecurityConfig).
@Tag(name = "Problem reports", description = "Problems customers report, and the admin's list of them")
@RestController
@RequestMapping("/api/v1")
public class ProblemReportController {

    private final ProblemReportService reports;

    public ProblemReportController(ProblemReportService reports) {
        this.reports = reports;
    }

    @Operation(summary = "Report a problem",
            description = """
            Optionally about one of the customer's own bookings (another's is a 404), a category, and
            10 to 1000 characters once trimmed (else a 400). At most 5 an hour per customer (then a 429).
            """)
    @PostMapping("/me/problems")
    public ResponseEntity<MyProblemReportDto> report(@Valid @RequestBody ProblemReportRequestDto body,
                                                     @AuthenticationPrincipal User actor) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(reports.report(actor, body.bookingId(), body.category(), body.description()));
    }

    @Operation(summary = "The customer's own reports and where each stands, the newest first")
    @GetMapping("/me/problems")
    public List<MyProblemReportDto> mine(@AuthenticationPrincipal User actor) {
        return reports.mine(actor);
    }

    @Operation(summary = "Every report, or those with one status, the newest first")
    @GetMapping("/admin/problems")
    public List<AdminProblemReportDto> all(@RequestParam(required = false) Status status) {
        return reports.all(status);
    }

    @Operation(summary = "Move a report to OPEN, REVIEWING or RESOLVED",
            description = "Audited with the old and new status only, never the description.")
    @PatchMapping("/admin/problems/{id}")
    public AdminProblemReportDto move(@PathVariable Long id, @Valid @RequestBody ProblemStatusRequestDto body,
                                      @AuthenticationPrincipal User actor) {
        return reports.move(id, body.status(), actor);
    }
}
