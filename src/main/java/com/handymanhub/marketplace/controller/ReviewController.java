package com.handymanhub.marketplace.controller;

import com.handymanhub.identity.User;
import com.handymanhub.marketplace.dto.request.ReviewRequestDto;
import com.handymanhub.marketplace.dto.response.AdminReviewDto;
import com.handymanhub.marketplace.dto.response.OwnReviewDto;
import com.handymanhub.marketplace.dto.response.RatingSummaryDto;
import com.handymanhub.marketplace.dto.response.ReviewResponseDto;
import com.handymanhub.marketplace.dto.response.WorkerFeedbackDto;
import com.handymanhub.marketplace.service.ReviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
// ENDPOINTS:
//
// POST /api/v1/reviews                  — the booking's customer rates a completed job, once
// GET  /api/v1/reviews/worker/{id}      — public: a worker's reviews, newest first, 10 a page
// GET  /api/v1/workers/{id}/rating      — public: the averages and count
// GET  /api/v1/me/reviews               — a customer's own reviews (which bookings are rated)
// GET  /api/v1/me/feedback              — a worker's own rating and reviews
// GET  /api/v1/admin/reviews            — admins: every review, hidden ones too
// POST /api/v1/admin/reviews/{id}/hide  — admins: hide an abusive review
//
// Who may call each is in SecurityConfig; whose review it is, in ReviewService.
// No response names a customer by more than first name and last initial.
// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

@Tag(name = "Reviews", description = "Customer ratings of completed jobs, kept apart from mentor-verified skills")
@RestController
@RequestMapping("/api/v1")
public class ReviewController {

    private static final int PAGE_SIZE = 10;
    private static final int MAX_PAGE_SIZE = 50;

    private final ReviewService reviewService;

    public ReviewController(ReviewService reviewService) {
        this.reviewService = reviewService;
    }

    @Operation(
            summary = "Rate a completed booking",
            description = "Only the booking's customer, only once it is COMPLETED, and only once. Overall 1-5, "
                    + "optional punctuality, workQuality, behaviour and cleanliness (each 1-5), and an optional "
                    + "comment of up to 500 characters. The worker is taken from the booking."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Review created"),
            @ApiResponse(responseCode = "400", description = "A rating out of 1-5, or a comment too long"),
            @ApiResponse(responseCode = "403", description = "Not this booking's customer"),
            @ApiResponse(responseCode = "404", description = "Booking not found"),
            @ApiResponse(responseCode = "409", description = "Booking not completed, or already reviewed")
    })
    @PostMapping("/reviews")
    public ResponseEntity<OwnReviewDto> createReview(
            @Valid @RequestBody ReviewRequestDto dto,
            @AuthenticationPrincipal User actor) {
        return ResponseEntity.status(HttpStatus.CREATED).body(reviewService.create(dto, actor));
    }

    @Operation(summary = "A worker's reviews", description = "Public. Newest first; hidden reviews left out.")
    @GetMapping("/reviews/worker/{workerId}")
    public Page<ReviewResponseDto> getWorkerReviews(
            @PathVariable Long workerId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "" + PAGE_SIZE) int size) {
        return reviewService.getByWorker(workerId, pageOf(page, size));
    }

    @Operation(
            summary = "A worker's customer rating",
            description = "{ averageRating, totalReviews, punctuality, workQuality, behaviour, cleanliness }. "
                    + "averageRating is 0 with no reviews; a part is null when no review gave it."
    )
    @GetMapping("/workers/{workerId}/rating")
    public RatingSummaryDto getWorkerRating(@PathVariable Long workerId) {
        return reviewService.getRating(workerId);
    }

    @Operation(summary = "The signed-in customer's own reviews")
    @GetMapping("/me/reviews")
    public List<OwnReviewDto> getOwnReviews(@AuthenticationPrincipal User actor) {
        return reviewService.getOwn(actor);
    }

    @Operation(summary = "The signed-in worker's own customer rating and reviews")
    @GetMapping("/me/feedback")
    public WorkerFeedbackDto getOwnFeedback(@AuthenticationPrincipal User actor,
                                            @RequestParam(defaultValue = "0") int page) {
        return reviewService.getOwnFeedback(actor, pageOf(page, PAGE_SIZE));
    }

    @Operation(summary = "Every review, hidden ones too (ADMIN)")
    @GetMapping("/admin/reviews")
    public Page<AdminReviewDto> getForAdmin(@RequestParam(required = false) Long workerId,
                                            @RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "20") int size) {
        return reviewService.getForAdmin(workerId, pageOf(page, size));
    }

    @Operation(summary = "Hide an abusive review (ADMIN)",
            description = "It then counts in no average and shows in no list but the admin's. Repeating is harmless.")
    @PostMapping("/admin/reviews/{id}/hide")
    public AdminReviewDto hide(@PathVariable Long id, @AuthenticationPrincipal User actor) {
        return reviewService.hide(id, actor);
    }

    private static PageRequest pageOf(int page, int size) {
        return PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE));
    }
}
