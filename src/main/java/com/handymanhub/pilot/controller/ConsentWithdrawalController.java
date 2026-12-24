package com.handymanhub.pilot.controller;

import com.handymanhub.identity.User;
import com.handymanhub.pilot.service.ConsentWithdrawalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

// ADMIN only, by SecurityConfig's /api/v1/admin/** rule.
@Tag(name = "Consent withdrawal", description = "Erasing a participant who has withdrawn")
@RestController
@RequestMapping("/api/v1/admin/workers")
public class ConsentWithdrawalController {

    private final ConsentWithdrawalService withdrawals;

    public ConsentWithdrawalController(ConsentWithdrawalService withdrawals) {
        this.withdrawals = withdrawals;
    }

    @Operation(summary = "Record a worker's withdrawal: erases their personal data, permanently")
    @PostMapping("/{workerProfileId}/consent-withdrawal")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void withdraw(@PathVariable Long workerProfileId, @AuthenticationPrincipal User actor) {
        withdrawals.withdraw(actor, workerProfileId);
    }
}
