package com.handymanhub.evidence.controller;

import com.handymanhub.evidence.dto.EvidenceDto;
import com.handymanhub.evidence.dto.EvidenceRequestDto;
import com.handymanhub.evidence.dto.MediaUploadDto;
import com.handymanhub.evidence.dto.MediaUploadRequestDto;
import com.handymanhub.evidence.service.EvidenceService;
import com.handymanhub.identity.User;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/evidence")
public class EvidenceController {

    private final EvidenceService evidenceService;

    public EvidenceController(EvidenceService evidenceService) {
        this.evidenceService = evidenceService;
    }

    // PUT under a client-generated id: a phone that didn't hear the answer
    // sends the same request again and gets 200 with the same row.
    @PutMapping("/{id}")
    public ResponseEntity<EvidenceDto> put(@PathVariable UUID id,
                                           @Valid @RequestBody EvidenceRequestDto request,
                                           @AuthenticationPrincipal User actor) {
        EvidenceService.PutResult result = evidenceService.put(id, actor, request);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(result.evidence());
    }

    // 201 for a retry too: it answers with a working upload URL either way.
    @PostMapping("/{id}/media-uploads")
    @ResponseStatus(HttpStatus.CREATED)
    public MediaUploadDto requestUpload(@PathVariable UUID id,
                                        @Valid @RequestBody MediaUploadRequestDto request,
                                        @AuthenticationPrincipal User actor) {
        return evidenceService.requestUpload(id, actor, request);
    }

    // Safe to retry: a submitted item answers 200 as it is.
    @PostMapping("/{id}/submit")
    public EvidenceDto submit(@PathVariable UUID id, @AuthenticationPrincipal User actor) {
        return evidenceService.submit(id, actor);
    }

    @GetMapping("/{id}")
    public EvidenceDto get(@PathVariable UUID id, @AuthenticationPrincipal User actor) {
        return evidenceService.get(id, actor);
    }
}
