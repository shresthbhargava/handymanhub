package com.handymanhub.catalogue.controller;

import com.handymanhub.audit.AuditActor;
import com.handymanhub.catalogue.dto.TaskRequestDto;
import com.handymanhub.catalogue.dto.TaskResponseDto;
import com.handymanhub.catalogue.dto.TradeRequestDto;
import com.handymanhub.catalogue.dto.TradeResponseDto;
import com.handymanhub.catalogue.service.CatalogueAdminService;
import com.handymanhub.catalogue.service.TradeExistsException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

// ADMIN only, by SecurityConfig's /api/v1/admin/** rule.
// The principal is read by expression: identity depends on catalogue, so importing
// its User here would make a module cycle.
@Tag(name = "Catalogue administration", description = "Trades, tasks and rubrics")
@RestController
@RequestMapping("/api/v1/admin")
public class CatalogueAdminController {

    private static final Logger log = LoggerFactory.getLogger(CatalogueAdminController.class);

    private final CatalogueAdminService catalogue;

    public CatalogueAdminController(CatalogueAdminService catalogue) {
        this.catalogue = catalogue;
    }

    @Operation(summary = "Create a trade")
    @PostMapping("/trades")
    @ResponseStatus(HttpStatus.CREATED)
    public TradeResponseDto createTrade(@AuthenticationPrincipal(expression = "id") Long adminId,
                                        @AuthenticationPrincipal(expression = "role.name()") String role,
                                        @Valid @RequestBody TradeRequestDto request) {
        return catalogue.createTrade(new AuditActor(adminId, role), request);
    }

    @Operation(summary = "Add a task to a trade")
    @PostMapping("/trades/{code}/tasks")
    @ResponseStatus(HttpStatus.CREATED)
    public TaskResponseDto createTask(@AuthenticationPrincipal(expression = "id") Long adminId,
                                      @AuthenticationPrincipal(expression = "role.name()") String role,
                                      @PathVariable String code,
                                      @Valid @RequestBody TaskRequestDto request) {
        return catalogue.createTask(new AuditActor(adminId, role), code, request);
    }

    @Operation(summary = "Replace a task",
            description = "Changing difficulty or safetyCritical re-weights every score computed from then on. "
                    + "An omitted nosCode is cleared; an omitted rubricJson is kept, and \"[]\" clears it.")
    @PutMapping("/tasks/{taskId}")
    public TaskResponseDto updateTask(@AuthenticationPrincipal(expression = "id") Long adminId,
                                      @AuthenticationPrincipal(expression = "role.name()") String role,
                                      @PathVariable Long taskId,
                                      @Valid @RequestBody TaskRequestDto request) {
        return catalogue.updateTask(new AuditActor(adminId, role), taskId, request);
    }

    /** The usual 409, with the trade that is already there, so that it can be chosen instead. */
    @ExceptionHandler(TradeExistsException.class)
    public ResponseEntity<Map<String, Object>> tradeExists(TradeExistsException ex) {
        log.warn("Conflict: {} ({})", ex.getMessage(), ex.getExisting().code());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", LocalDateTime.now());
        body.put("status", HttpStatus.CONFLICT.value());
        body.put("error", HttpStatus.CONFLICT.getReasonPhrase());
        body.put("message", ex.getMessage());
        body.put("existing", ex.getExisting());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
    }
}
