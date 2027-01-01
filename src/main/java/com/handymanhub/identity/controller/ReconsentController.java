package com.handymanhub.identity.controller;

import com.handymanhub.identity.ConsentMethod;
import com.handymanhub.identity.ConsentRegistry;
import com.handymanhub.identity.ProfileDirectory;
import com.handymanhub.identity.User;
import com.handymanhub.identity.WorkerRef;
import com.handymanhub.identity.dto.request.AgreeRequestDto;
import com.handymanhub.identity.dto.request.WorkerConsentRequestDto;
import com.handymanhub.identity.dto.response.ConsentIdDto;
import com.handymanhub.identity.dto.response.MyConsentDto;
import com.handymanhub.shared.ResourceNotFoundException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// /me/consent is WORKER only and /admin/** ADMIN only, by SecurityConfig.
@Tag(name = "Re-consent", description = "Moving a worker to a newer consent version")
@RestController
@RequestMapping("/api/v1")
public class ReconsentController {

    private final ConsentRegistry consents;
    private final ProfileDirectory profiles;

    public ReconsentController(ConsentRegistry consents, ProfileDirectory profiles) {
        this.consents = consents;
        this.profiles = profiles;
    }

    @Operation(summary = "The consent version the caller is on, and whether it is the current one")
    @GetMapping("/me/consent")
    public MyConsentDto mine(@AuthenticationPrincipal User worker) {
        String active = consents.activeVersion(worker.getId()).orElse(null);
        String current = consents.currentVersion();
        return new MyConsentDto(active, current, current.equals(active));
    }

    @Operation(summary = "Agree to the current consent version",
            description = "201 if a consent was recorded, 200 if the caller was already on this version.")
    @PostMapping("/me/consent")
    public ResponseEntity<ConsentIdDto> agree(@AuthenticationPrincipal User worker,
                                              @Valid @RequestBody AgreeRequestDto request) {
        return answer(consents.reconsent(worker.getId(), request.version(), request.language(),
                ConsentMethod.SELF, null, null));
    }

    @Operation(summary = "Record a worker's agreement to the current consent version",
            description = "For a worker who can't read it: staff read it aloud and a witness attests.")
    @PostMapping("/admin/workers/{workerProfileId}/consent")
    public ResponseEntity<ConsentIdDto> record(@AuthenticationPrincipal User admin,
                                               @PathVariable Long workerProfileId,
                                               @Valid @RequestBody WorkerConsentRequestDto request) {
        WorkerRef worker = profiles.workerByProfileId(workerProfileId)
                .orElseThrow(() -> new ResourceNotFoundException("Worker profile", workerProfileId));
        return answer(consents.reconsent(worker.userId(), request.version(), request.language(),
                ConsentMethod.valueOf(request.method()), request.witnessUserId(), admin));
    }

    private static ResponseEntity<ConsentIdDto> answer(ConsentRegistry.Reconsent reconsent) {
        return ResponseEntity.status(reconsent.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(new ConsentIdDto(reconsent.consentId()));
    }
}
