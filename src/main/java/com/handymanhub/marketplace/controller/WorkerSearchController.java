package com.handymanhub.marketplace.controller;

import com.handymanhub.marketplace.dto.response.PageResponseDto;
import com.handymanhub.marketplace.dto.response.WorkerSearchResultDto;
import com.handymanhub.marketplace.service.WorkerSearchCriteria;
import com.handymanhub.marketplace.service.WorkerSearchCriteria.Sort;
import com.handymanhub.marketplace.service.WorkerSearchService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

// A marketplace read under /api/v1/workers/**: SecurityConfig's MARKETPLACE_READS,
// so closed wherever app.marketplace.public is false, like every other list.
@Tag(name = "Worker Skills", description = "Assign trade skills to workers and search workers by skill + location")
@RestController
public class WorkerSearchController {

    private final WorkerSearchService search;

    public WorkerSearchController(WorkerSearchService search) {
        this.search = search;
    }

    @Operation(
            summary = "Find available workers: filters, sorts and pages of 20",
            description = """
            Every parameter is optional.
            - skillId: the trade
            - pincode: 6 digits; or area: a PIN code's first 2 to 5 digits, or a place name
              (matched against onboarded workers' districts, the only area field there is)
            - minRate, maxRate: ₹ a day, 0 to 20000; a worker with no rate is left out when set
            - minRating: 1 to 5, the customer rating; a worker with no reviews is left out when set
            - verifiedOnly: only mentor-verified listings (see MentorCheckedWork)
            - sort: BEST_RATED (default), PRICE_LOW, PRICE_HIGH, MOST_VERIFIED
            - page: from 0
            Anything out of range is 400. Customer rating and mentor verification are separate fields.
            """
    )
    @GetMapping("/api/v1/workers/find")
    public ResponseEntity<PageResponseDto<WorkerSearchResultDto>> find(
            @RequestParam(required = false) Long skillId,
            @RequestParam(required = false) String pincode,
            @RequestParam(required = false) String area,
            @RequestParam(required = false) BigDecimal minRate,
            @RequestParam(required = false) BigDecimal maxRate,
            @RequestParam(required = false) Integer minRating,
            @RequestParam(required = false) Boolean verifiedOnly,
            @RequestParam(required = false) Sort sort,
            @RequestParam(required = false) Integer page) {
        WorkerSearchCriteria criteria = WorkerSearchCriteria.of(skillId, pincode, area, minRate, maxRate,
                minRating, verifiedOnly, sort, page);
        return ResponseEntity.ok(PageResponseDto.from(search.search(criteria)));
    }
}
