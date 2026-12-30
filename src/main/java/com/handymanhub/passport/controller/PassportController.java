package com.handymanhub.passport.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.identity.User;
import com.handymanhub.passport.config.PassportProperties;
import com.handymanhub.passport.dto.IssuePassportRequestDto;
import com.handymanhub.passport.dto.IssuedPassportDto;
import com.handymanhub.passport.dto.PassportKeysDto;
import com.handymanhub.passport.dto.PassportStatusDto;
import com.handymanhub.passport.dto.PassportStatusRequestDto;
import com.handymanhub.passport.service.PassportService;
import com.handymanhub.shared.ResourceNotFoundException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

// Roles by SecurityConfig: /me/passport/** is WORKER only, /admin/** ADMIN
// only; status and keys are public. With app.passport.enabled=false (the pilot server) every one is a 404.
@Tag(name = "Passport", description = "Signed skill passports: counts of assessed work, verifiable by anyone")
@RestController
@RequestMapping("/api/v1")
public class PassportController {

    private static final ObjectMapper BODY = new ObjectMapper()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    private static final CacheControl KEYS_CACHE = CacheControl.maxAge(Duration.ofDays(1)).cachePublic();

    private final PassportService passports;
    private final boolean enabled;

    public PassportController(PassportService passports, PassportProperties properties) {
        this.passports = passports;
        this.enabled = properties.enabled();
    }

    @Operation(summary = "A new passport for the calling worker; earlier ones stop being current")
    @PostMapping("/me/passport")
    public ResponseEntity<IssuedPassportDto> issue(@Valid @RequestBody IssuePassportRequestDto request,
                                                   @AuthenticationPrincipal User actor) {
        requireEnabled();
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(passports.issue(actor, request.name()));
    }

    @Operation(summary = "The calling worker's passports stop being current")
    @PostMapping("/me/passport/revoke")
    public ResponseEntity<Void> revoke(@AuthenticationPrincipal User actor) {
        requireEnabled();
        passports.revokeOwn(actor);
        return ResponseEntity.noContent().build();
    }

    // ADMIN only, by SecurityConfig's /api/v1/admin/** rule.
    @Operation(summary = "A worker's passports stop being current (a lost phone)")
    @PostMapping("/admin/workers/{workerProfileId}/passports/revoke")
    public ResponseEntity<Void> revokeFor(@PathVariable Long workerProfileId, @AuthenticationPrincipal User actor) {
        requireEnabled();
        passports.revokeFor(actor, workerProfileId);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Whether a passport is still current: \"current\" or \"not_current\"")
    @PostMapping("/passport/status")
    public ResponseEntity<PassportStatusDto> status(@RequestBody(required = false) String body) {
        requireEnabled();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(passports.isCurrent(pid(body)) ? PassportStatusDto.CURRENT : PassportStatusDto.NOT_CURRENT);
    }

    @Operation(summary = "The public keys that verify passports")
    @GetMapping("/passport/keys")
    public ResponseEntity<PassportKeysDto> keys() {
        requireEnabled();
        PassportKeysDto keys = passports.keys();
        // Without a current key (missing or broken pair) phones must not keep
        // that answer for a day: they check again once the keys are fixed.
        return ResponseEntity.ok().cacheControl(passports.hasCurrentKey() ? KEYS_CACHE : CacheControl.noCache())
                .body(keys);
    }

    // Read here, not by the message converter: a body that fails to parse is
    // just not current, and its text never reaches the error log.
    private static String pid(String body) {
        if (body == null) {
            return null;
        }
        try {
            return BODY.readValue(body, PassportStatusRequestDto.class).pid();
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    private void requireEnabled() {
        if (!enabled) {
            throw new ResourceNotFoundException("Not found");
        }
    }
}
