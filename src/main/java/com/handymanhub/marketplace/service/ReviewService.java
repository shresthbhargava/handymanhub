package com.handymanhub.marketplace.service;

import com.handymanhub.audit.AuditActor;
import com.handymanhub.audit.AuditService;
import com.handymanhub.identity.ProfileDirectory;
import com.handymanhub.identity.User;
import com.handymanhub.identity.WorkerRef;
import com.handymanhub.marketplace.dto.request.ReviewRequestDto;
import com.handymanhub.marketplace.dto.response.AdminReviewDto;
import com.handymanhub.marketplace.dto.response.OwnReviewDto;
import com.handymanhub.marketplace.dto.response.RatingSummaryDto;
import com.handymanhub.marketplace.dto.response.ReviewResponseDto;
import com.handymanhub.marketplace.dto.response.WorkerFeedbackDto;
import com.handymanhub.marketplace.model.Booking;
import com.handymanhub.marketplace.model.Booking.Status;
import com.handymanhub.marketplace.model.Review;
import com.handymanhub.marketplace.repository.BookingRepository;
import com.handymanhub.marketplace.repository.ReviewRepository;
import com.handymanhub.shared.ConflictException;
import com.handymanhub.shared.ResourceNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
// BUSINESS RULES — each rule has a reason:
//
// Rule 1: Booking must exist (404).
// Rule 2: Only the booking's own customer reviews it (403).
//   → Reviews are a trust signal; anyone else writing them makes them worthless.
// Rule 3: Booking must be COMPLETED (409).
//   → You can't review a service that hasn't happened, or was cancelled.
// Rule 4: One review per booking (409), checked here and by the UNIQUE
//   constraint on booking_id, which settles a race.
// Rule 5: customer, worker and contractor come FROM the booking, never from
//   the request.
//
// A customer rating is what customers said, kept apart from the mentor-verified
// skill scores: the scoring, assessment and passport modules never read it
// (ReviewSeparationTest).
// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

@Service
public class ReviewService {

    private static final Logger log = LoggerFactory.getLogger(ReviewService.class);

    private final ReviewRepository reviewRepository;
    private final BookingRepository bookingRepository;
    private final ListingVisibility visibility;
    private final ProfileDirectory profiles;
    private final AuditService audit;
    private final Clock clock;

    public ReviewService(ReviewRepository reviewRepository,
                         BookingRepository bookingRepository,
                         ListingVisibility visibility,
                         ProfileDirectory profiles,
                         AuditService audit,
                         Clock clock) {
        this.reviewRepository = reviewRepository;
        this.bookingRepository = bookingRepository;
        this.visibility = visibility;
        this.profiles = profiles;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public OwnReviewDto create(ReviewRequestDto dto, User actor) {
        log.info("Creating review for booking id={}", dto.getBookingId());

        Booking booking = bookingRepository.findById(dto.getBookingId())
                .orElseThrow(() -> new ResourceNotFoundException("Booking", dto.getBookingId()));

        if (!Ownership.owns(actor, booking.getCustomer())) {
            throw new AccessDeniedException("Only the booking's customer can review it");
        }
        if (booking.getStatus() != Status.COMPLETED) {
            throw new ConflictException(
                    "Can only review COMPLETED bookings. This booking is: " + booking.getStatus());
        }
        if (reviewRepository.findByBookingId(dto.getBookingId()).isPresent()) {
            throw new ConflictException("Review already exists for booking id=" + dto.getBookingId());
        }

        String comment = dto.getComment() == null || dto.getComment().isBlank() ? null : dto.getComment().trim();
        Review review = Review.builder()
                .booking(booking)
                .customer(booking.getCustomer())
                .worker(booking.getWorker())
                .contractor(booking.getContractor())
                .rating(dto.getRating())
                .punctuality(dto.getPunctuality())
                .workQuality(dto.getWorkQuality())
                .behaviour(dto.getBehaviour())
                .cleanliness(dto.getCleanliness())
                .comment(comment)
                .build();

        Review saved;
        try {
            saved = reviewRepository.saveAndFlush(review);
        } catch (DataIntegrityViolationException e) {
            // Two at once: the UNIQUE constraint kept one.
            throw new ConflictException("Review already exists for booking id=" + dto.getBookingId());
        }
        log.info("Review created id={} for booking id={}", saved.getId(), booking.getId());
        return toOwnDto(saved);
    }

    /** The signed-in customer's own reviews, one per booking reviewed. */
    @Transactional(readOnly = true)
    public List<OwnReviewDto> getOwn(User actor) {
        if (actor.getEmail() == null) {
            return List.of();
        }
        return reviewRepository.findByCustomerEmail(actor.getEmail()).stream()
                .filter(review -> Ownership.owns(actor, review.getCustomer()))
                .map(ReviewService::toOwnDto).toList();
    }

    @Transactional(readOnly = true)
    public Page<ReviewResponseDto> getByWorker(Long workerId, Pageable pageable) {
        requireListed(workerId);
        return reviewRepository.findShownByWorkerId(workerId, pageable).map(ReviewService::toPublicDto);
    }

    @Transactional(readOnly = true)
    public RatingSummaryDto getRating(Long workerId) {
        requireListed(workerId);
        return summaryOf(workerId);
    }

    /** The signed-in worker's own rating and reviews, whether or not their listing is public. */
    @Transactional(readOnly = true)
    public WorkerFeedbackDto getOwnFeedback(User actor, Pageable pageable) {
        Long listing = profiles.workerByUserId(actor.getId()).map(WorkerRef::workerListingId).orElse(null);
        if (listing == null) {
            return new WorkerFeedbackDto(RatingSummaryDto.none(), new PageImpl<>(List.of(), pageable, 0));
        }
        return new WorkerFeedbackDto(summaryOf(listing),
                reviewRepository.findShownByWorkerId(listing, pageable).map(ReviewService::toPublicDto));
    }

    // ─── Moderation (admin) ─────────────────────────────────────

    @Transactional(readOnly = true)
    public Page<AdminReviewDto> getForAdmin(Long workerId, Pageable pageable) {
        Page<Review> page = workerId == null
                ? reviewRepository.findAllNewestFirst(pageable)
                : reviewRepository.findAllByWorkerNewestFirst(workerId, pageable);
        return page.map(ReviewService::toAdminDto);
    }

    /**
     * Hides an abusive review: it then counts in no average and shows in no list
     * but this one. Asking again changes nothing. The audit row names the review,
     * never its text.
     */
    @Transactional
    public AdminReviewDto hide(Long id, User admin) {
        Review review = reviewRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Review", id));
        if (review.getHiddenAt() == null) {
            review.hide(clock.instant().truncatedTo(ChronoUnit.MICROS), admin.getId());
            audit.record(new AuditActor(admin.getId(), admin.getRole().name()), "REVIEW_HIDDEN",
                    "review", id.toString(), Map.of());
            log.info("Review id={} hidden by admin id={}", id, admin.getId());
        }
        return toAdminDto(review);
    }

    // Unknown, withdrawn and (for a non-admin) private listings answer alike, so
    // none reveals that someone withdrew or is in the pilot.
    private void requireListed(Long workerId) {
        visibility.publicListing(workerId);
    }

    private RatingSummaryDto summaryOf(Long workerId) {
        ReviewRepository.Totals totals = reviewRepository.totalsByWorkerId(workerId);
        long count = totals.count() == null ? 0 : totals.count();
        if (count == 0) {
            return RatingSummaryDto.none();
        }
        return new RatingSummaryDto(round(totals.overall()), count, roundOrNull(totals.punctuality()),
                roundOrNull(totals.workQuality()), roundOrNull(totals.behaviour()), roundOrNull(totals.cleanliness()));
    }

    private static double round(Double value) {
        return value == null ? 0.0 : Math.round(value * 10.0) / 10.0;
    }

    private static Double roundOrNull(Double value) {
        return value == null ? null : round(value);
    }

    // ── DTO mapping ─────────────────────────────────────────────

    private static ReviewResponseDto toPublicDto(Review r) {
        return new ReviewResponseDto(r.getId(), r.getRating(), r.getPunctuality(), r.getWorkQuality(),
                r.getBehaviour(), r.getCleanliness(), r.getComment(), ReviewerName.of(r.getCustomer().getName()),
                r.getCreatedAt());
    }

    private static OwnReviewDto toOwnDto(Review r) {
        return new OwnReviewDto(r.getId(), r.getBooking().getId(), r.getRating(), r.getPunctuality(),
                r.getWorkQuality(), r.getBehaviour(), r.getCleanliness(), r.getComment(), r.getCreatedAt());
    }

    private static AdminReviewDto toAdminDto(Review r) {
        return new AdminReviewDto(r.getId(),
                r.getWorker() == null ? null : r.getWorker().getId(),
                r.getWorker() == null ? null : r.getWorker().getName(),
                ReviewerName.of(r.getCustomer().getName()),
                r.getRating(), r.getPunctuality(), r.getWorkQuality(), r.getBehaviour(), r.getCleanliness(),
                r.getComment(), r.getCreatedAt(), r.getHiddenAt() != null, r.getHiddenAt());
    }
}
