package com.handymanhub.pilot.controller;

import com.handymanhub.identity.User;
import com.handymanhub.pilot.dto.PracticalTestListDto;
import com.handymanhub.pilot.dto.PracticalTestListFreezeDto;
import com.handymanhub.pilot.dto.PracticalTestListRequestDto;
import com.handymanhub.pilot.dto.PracticalTestListTasksDto;
import com.handymanhub.pilot.service.PracticalTestListService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

// ADMIN only, by SecurityConfig's /api/v1/admin/** rule.
@Tag(name = "Practical-test lists (admin)", description = "Make, edit and freeze a trade's list")
@RestController
@RequestMapping("/api/v1/admin/practical-test-lists")
public class PracticalTestListAdminController {

    private final PracticalTestListService lists;

    public PracticalTestListAdminController(PracticalTestListService lists) {
        this.lists = lists;
    }

    @Operation(summary = "Start a draft list for a trade", description = "A trade has at most one draft: a second is 409.")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PracticalTestListDto create(@AuthenticationPrincipal User admin,
                                       @Valid @RequestBody PracticalTestListRequestDto request) {
        return lists.create(admin, request);
    }

    @Operation(summary = "Replace a draft's tasks", description = "A frozen list is 409.")
    @PutMapping("/{id}/tasks")
    public PracticalTestListDto replaceTasks(@AuthenticationPrincipal User admin, @PathVariable Long id,
                                             @Valid @RequestBody PracticalTestListTasksDto request) {
        return lists.replaceTasks(admin, id, request);
    }

    @Operation(summary = "Freeze a draft",
            description = "Once frozen, it is the trade's current list. Over tests already recorded under the "
                    + "current list, it needs confirm=true and a reason (409 otherwise).")
    @PostMapping("/{id}/freeze")
    public PracticalTestListDto freeze(@AuthenticationPrincipal User admin, @PathVariable Long id,
                                       @Valid @RequestBody(required = false) PracticalTestListFreezeDto request) {
        return lists.freeze(admin, id, request);
    }
}
