package com.handymanhub.pilot.controller;

import com.handymanhub.pilot.dto.PracticalTestListDto;
import com.handymanhub.pilot.service.PracticalTestListService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

// ADMIN and ASSESSOR only, by SecurityConfig: the list is meant to be independent
// of evidence, so no worker or mentor sees it.
@Tag(name = "Practical-test lists", description = "The tasks each trade's workers are tested on, by version")
@RestController
@RequestMapping("/api/v1/pilot/practical-test-lists")
public class PracticalTestListController {

    private final PracticalTestListService lists;

    public PracticalTestListController(PracticalTestListService lists) {
        this.lists = lists;
    }

    // Optional to Spring so that leaving it out is a 400 with our message.
    @Operation(summary = "Every version of a trade's list, newest first, the draft included")
    @GetMapping
    public List<PracticalTestListDto> ofTrade(@RequestParam(required = false) Long tradeId) {
        if (tradeId == null) {
            throw new IllegalArgumentException("tradeId is required");
        }
        return lists.ofTrade(tradeId);
    }

    @Operation(summary = "Each trade's current list: its highest frozen version")
    @GetMapping("/current")
    public List<PracticalTestListDto> current() {
        return lists.current();
    }
}
