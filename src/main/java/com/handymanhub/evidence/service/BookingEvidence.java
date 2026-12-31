package com.handymanhub.evidence.service;

import com.handymanhub.catalogue.TradeCatalogue;
import com.handymanhub.catalogue.TradeInfo;
import com.handymanhub.evidence.dto.AttachableBookingDto;
import com.handymanhub.evidence.model.EvidenceStatus;
import com.handymanhub.evidence.repository.EvidenceRepository;
import com.handymanhub.identity.ConsentRegistry;
import com.handymanhub.identity.ProfileDirectory;
import com.handymanhub.identity.User;
import com.handymanhub.marketplace.CompletedBooking;
import com.handymanhub.marketplace.CompletedBookings;
import com.handymanhub.shared.ConflictException;
import com.handymanhub.shared.ResourceNotFoundException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * The rules by which a finished job becomes evidence (spec 4.7): the worker's
 * own, completed in the last 30 days, of a skill linked to a trade, and once
 * submitted: a draft that holds a booking is replaced by the next attach. And
 * only under a consent version that covers photos of a booked job.
 */
@Service
@EnableConfigurationProperties(BookingEvidenceProperties.class)
public class BookingEvidence {

    /** Sent as the answer's message: the phone has its own words for each. */
    static final String TOO_OLD = "bookingTooOld";
    static final String NOT_ATTACHABLE = "bookingNotAttachable";
    static final String ALREADY_HAS_EVIDENCE = "bookingAlreadyHasEvidence";
    static final String CONSENT_NOT_COVERED = "consentDoesNotCoverBookingPhotos";

    private static final Duration OFFERED_FOR = Duration.ofDays(30);

    private final CompletedBookings bookings;
    private final EvidenceRepository evidence;
    private final ProfileDirectory profiles;
    private final TradeCatalogue catalogue;
    private final Clock clock;
    private final boolean enabled;
    private final ConsentRegistry consents;
    private final List<String> consentVersions;

    public BookingEvidence(CompletedBookings bookings, EvidenceRepository evidence, ProfileDirectory profiles,
                           TradeCatalogue catalogue, Clock clock,
                           @Value("${app.booking-evidence.enabled:true}") boolean enabled,
                           ConsentRegistry consents, BookingEvidenceProperties properties) {
        this.bookings = bookings;
        this.evidence = evidence;
        this.profiles = profiles;
        this.catalogue = catalogue;
        this.clock = clock;
        this.enabled = enabled;
        this.consents = consents;
        this.consentVersions = properties.consentVersions();
    }

    /** 404 where the pilot switch is off. */
    void requireEnabled() {
        if (!enabled) {
            throw new ResourceNotFoundException("Booking evidence is not available here");
        }
    }

    @Transactional(readOnly = true)
    public List<AttachableBookingDto> attachableFor(User actor) {
        requireEnabled();
        return profiles.workerByUserId(actor.getId())
                .map(worker -> {
                    // A 409, not an empty list, which would read as "no jobs".
                    requireConsentCovers(worker.userId());
                    return bookings.forWorker(worker.workerListingId(), oldest()).stream()
                            .filter(booking -> booking.tradeId() != null && !hasSubmittedEvidence(booking.id()))
                            .map(this::toDto)
                            .flatMap(Optional::stream)
                            .toList();
                })
                .orElseGet(List::of);
    }

    /** 409 unless the worker's active consent version covers photos of a booked job. */
    void requireConsentCovers(Long workerUserId) {
        if (consents.activeVersion(workerUserId).filter(consentVersions::contains).isEmpty()) {
            throw new ConflictException(CONSENT_NOT_COVERED);
        }
    }

    /**
     * Refuses unless the actor may attach a new item for this task to this
     * booking. Call it holding the worker's lock, so that two attaches take turns.
     */
    void check(User actor, Long bookingId, Long taskTradeId, boolean customerAgreed) {
        CompletedBooking booking = bookings.byId(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", bookingId));
        boolean own = profiles.workerByUserId(actor.getId())
                .map(worker -> worker.workerListingId().equals(booking.workerListingId()))
                .orElse(false);
        if (!own) {
            throw new AccessDeniedException("Not your booking");
        }
        if (!booking.isCompleted() || booking.completedAt() == null || booking.completedAt().isBefore(oldest())) {
            throw new ConflictException(TOO_OLD);
        }
        if (booking.tradeId() == null) {
            throw new ConflictException(NOT_ATTACHABLE);
        }
        if (!booking.tradeId().equals(taskTradeId)) {
            throw new IllegalArgumentException("The task is not in the booking's trade");
        }
        if (!customerAgreed) {
            throw new IllegalArgumentException("customerAgreedToPhotos must be true");
        }
        // Its draft, if it had one, has just been superseded.
        if (hasEvidence(bookingId)) {
            throw new ConflictException(ALREADY_HAS_EVIDENCE);
        }
    }

    private boolean hasSubmittedEvidence(Long bookingId) {
        return evidence.existsByBookingIdAndStatus(bookingId, EvidenceStatus.SUBMITTED);
    }

    private boolean hasEvidence(Long bookingId) {
        return evidence.existsByBookingIdAndStatusNot(bookingId, EvidenceStatus.WITHDRAWN);
    }

    private Instant oldest() {
        return clock.instant().minus(OFFERED_FOR);
    }

    private Optional<AttachableBookingDto> toDto(CompletedBooking booking) {
        return catalogue.findTrade(booking.tradeId()).map((TradeInfo trade) -> new AttachableBookingDto(
                booking.id(), booking.skillName(), booking.scheduledDate(),
                new AttachableBookingDto.Trade(trade.tradeId(), trade.code(), trade.nameEn(), trade.nameHi()),
                catalogue.tasksOf(trade.tradeId()).stream()
                        .map(t -> new AttachableBookingDto.Task(t.taskId(), t.tradeId(), t.code(), t.nameEn(),
                                t.nameHi(), t.difficulty(), t.safetyCritical()))
                        .toList()));
    }
}
