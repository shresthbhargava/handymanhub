package com.handymanhub.catalogue.controller;

import com.handymanhub.catalogue.dto.TaskResponseDto;
import com.handymanhub.catalogue.dto.TradeResponseDto;
import com.handymanhub.catalogue.service.CatalogueQueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

// Read-only and public: the catalogue is what workers and mentors pick tasks from.
// Writes come with admin onboarding in Phase 1.
@RestController
@RequestMapping("/api/v1/trades")
public class TradeController {

    private final CatalogueQueryService catalogue;

    public TradeController(CatalogueQueryService catalogue) {
        this.catalogue = catalogue;
    }

    @GetMapping
    public List<TradeResponseDto> listTrades() {
        return catalogue.listTrades();
    }

    @GetMapping("/{code}/tasks")
    public List<TaskResponseDto> listTasks(@PathVariable String code) {
        return catalogue.listTasks(code);
    }
}
