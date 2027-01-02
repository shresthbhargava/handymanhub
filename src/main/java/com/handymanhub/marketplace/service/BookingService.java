package com.handymanhub.marketplace.service;


import com.handymanhub.marketplace.dto.response.BookingResponseDto;
import com.handymanhub.marketplace.dto.response.MyBookingResponseDto;
import com.handymanhub.shared.ResourceNotFoundException;
import com.handymanhub.marketplace.model.Booking;
import com.handymanhub.marketplace.model.Booking.CancelledBy;
import com.handymanhub.marketplace.model.Booking.Status;
import com.handymanhub.marketplace.model.Contractor;
import com.handymanhub.marketplace.model.Customer;
import com.handymanhub.marketplace.model.Skill;
import com.handymanhub.marketplace.model.Worker;
import com.handymanhub.marketplace.repository.BookingRepository;
import com.handymanhub.marketplace.repository.ContractorRepository;
import com.handymanhub.marketplace.repository.CustomerRepository;
import com.handymanhub.marketplace.repository.SkillRepository;
import com.handymanhub.marketplace.repository.WorkerRepository;
import com.handymanhub.identity.ProfileDirectory;
import com.handymanhub.identity.User;
import com.handymanhub.identity.WorkerRef;
import com.handymanhub.shared.ConflictException;
import org.springframework.security.access.AccessDeniedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import static com.handymanhub.marketplace.service.Ownership.isAdmin;
import static com.handymanhub.marketplace.service.Ownership.owns;

@Service
public class BookingService {

    private static final Logger log = LoggerFactory.getLogger(BookingService.class);

    private final BookingRepository bookingRepository;
    private final CustomerRepository customerRepository;
    private final WorkerRepository workerRepository;
    private final ContractorRepository contractorRepository;
    private final SkillRepository skillRepository;
    private final ListingVisibility visibility;
    private final ProfileDirectory profiles;
    private final Clock clock;

    // How long a worker's list keeps a completed or cancelled job.
    private static final Duration FINISHED_LISTED_FOR = Duration.ofDays(30);

    // The pilot's calendar: a job's scheduled date is a date in India.
    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

    public BookingService(BookingRepository bookingRepository,
                          CustomerRepository customerRepository,
                          WorkerRepository workerRepository,
                          ContractorRepository contractorRepository,
                          SkillRepository skillRepository,
                          ListingVisibility visibility,
                          ProfileDirectory profiles,
                          Clock clock) {
        this.bookingRepository = bookingRepository;
        this.customerRepository = customerRepository;
        this.workerRepository = workerRepository;
        this.contractorRepository = contractorRepository;
        this.skillRepository = skillRepository;
        this.visibility = visibility;
        this.profiles = profiles;
        this.clock = clock;
    }

    // ─── Single-resource operations ────────────────────────────

    @Transactional(readOnly = true)
    public Booking getById(Long id, User actor) {
        Booking booking = bookingRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", id));
        requireOwnerOrAdmin(booking, actor);
        return booking;
    }

    // Longest booking the API accepts (BookingRequestDto @Max). An existing
    // booking can only overlap a new one if it started within this many days.
    private static final int MAX_DURATION_DAYS = 365;

    // READ_COMMITTED: after waiting on the worker or contractor lock, the overlap query must
    // see the booking the previous holder just committed. Under MySQL's default
    // REPEATABLE READ it could read an older snapshot and miss it.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Booking create(Long customerId, Long workerId, Long contractorId,
                          Long skillId, LocalDate scheduledDate,
                          Integer durationDays, String address, String notes,
                          User actor) {

        // Rule 1 — must have either worker or contractor, not neither
        if (workerId == null && contractorId == null) {
            throw new IllegalArgumentException(
                    "Booking must have either a worker or a contractor");
        }

        // Rule 2 — must not have both
        if (workerId != null && contractorId != null) {
            throw new IllegalArgumentException(
                    "Booking cannot have both a worker and a contractor");
        }

        log.info("Creating booking customerId={} workerId={} contractorId={}",
                customerId, workerId, contractorId);

        Customer customer = customerRepository.findById(customerId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer", customerId));

        // customerId comes from the request body, so never trust it on its own.
        if (!isAdmin(actor) && !owns(actor, customer)) {
            throw new AccessDeniedException("Cannot create a booking for another customer");
        }

        Skill skill = skillRepository.findById(skillId)
                .orElseThrow(() -> new ResourceNotFoundException("Skill", skillId));

        Worker worker = null;
        if (workerId != null) {
            // Lock the worker row for the rest of this transaction so two
            // requests can't both pass the overlap check and both insert.
            worker = workerRepository.findByIdForUpdate(workerId)
                    .orElseThrow(() -> ListingVisibility.notFound(workerId));
            // A pilot participant's (or a withdrawn) listing answers a customer
            // exactly like an unknown id: before the checks below, whose
            // messages would show that it exists.
            if (!isAdmin(actor) && visibility.hiddenFromNonAdmins(worker)) {
                throw ListingVisibility.notFound(workerId);
            }

            if (!worker.getAvailable()) {
                throw new IllegalArgumentException(
                        "Worker id=" + workerId + " is not available");
            }

            LocalDate newEnd = lastDay(scheduledDate, durationDays);
            List<Booking> nearby = bookingRepository.findActiveWorkerBookingsStartingBetween(
                    workerId, scheduledDate.minusDays(MAX_DURATION_DAYS - 1), newEnd, Status.CANCELLED);
            firstClash(nearby, scheduledDate, newEnd).ifPresent(clashDay -> {
                throw new ConflictException(
                        "Worker id=" + workerId + " is already booked on " + clashDay);
            });
        }

        Contractor contractor = null;
        if (contractorId != null) {
            // Locked like the worker above: a contractor is one crew.
            contractor = contractorRepository.findByIdForUpdate(contractorId)
                    .orElseThrow(() -> new ResourceNotFoundException("Contractor", contractorId));

            if (!contractor.getVerified()) {
                throw new IllegalArgumentException(
                        "Contractor id=" + contractorId + " is not verified yet");
            }

            LocalDate newEnd = lastDay(scheduledDate, durationDays);
            List<Booking> nearby = bookingRepository.findActiveContractorBookingsStartingBetween(
                    contractorId, scheduledDate.minusDays(MAX_DURATION_DAYS - 1), newEnd, Status.CANCELLED);
            firstClash(nearby, scheduledDate, newEnd).ifPresent(clashDay -> {
                throw new ConflictException(
                        "Contractor id=" + contractorId + " is already booked on " + clashDay);
            });
        }

        int days = durationDays != null ? durationDays : 1;
        Booking booking = Booking.builder()
                .customer(customer)
                .worker(worker)
                .contractor(contractor)
                .skill(skill)
                .scheduledDate(scheduledDate)
                .durationDays(days)
                .address(address)
                .notes(notes)
                .status(Status.PENDING)
                .build();
        // The worker's rate now, read under the row lock taken above.
        Quote quote = worker != null ? Quote.of(worker.getDailyRate(), days) : Quote.NONE;
        booking.setQuote(quote.dailyRate(), quote.total());

        Booking saved = bookingRepository.save(booking);
        log.info("Booking created id={} status=PENDING", saved.getId());
        return saved;
    }

    private static LocalDate lastDay(LocalDate first, Integer durationDays) {
        return first.plusDays((durationDays != null ? durationDays : 1) - 1);
    }

    /** The first day of from..to that one of the bookings already takes, if any does. */
    private static Optional<LocalDate> firstClash(List<Booking> bookings, LocalDate from, LocalDate to) {
        for (Booking existing : bookings) {
            LocalDate start = existing.getScheduledDate();
            LocalDate end = lastDay(start, existing.getDurationDays());
            // Two date ranges overlap when each one starts before the other ends.
            if (!start.isAfter(to) && !end.isBefore(from)) {
                return Optional.of(start.isAfter(from) ? start : from);
            }
        }
        return Optional.empty();
    }

    @Transactional
    public Booking updateStatus(Long id, Status newStatus, User actor) {
        Booking booking = lockedBooking(id);

        // On this endpoint only an admin confirms, starts or completes; a customer
        // may only cancel their own booking. Otherwise a customer could mark their
        // own booking COMPLETED and review it. Workers move their own jobs with
        // moveAsWorker.
        if (!isAdmin(actor)) {
            requireOwnerOrAdmin(booking, actor);
            if (newStatus != Status.CANCELLED) {
                throw new AccessDeniedException("Only cancelling is allowed here");
            }
        }

        CancelledBy by = isAdmin(actor) ? CancelledBy.ADMIN : CancelledBy.CUSTOMER;
        // A second tap of the same cancel: already done, by the same side.
        if (newStatus == Status.CANCELLED && alreadyCancelledBy(booking, by)) {
            return booking;
        }
        if (newStatus == Status.CANCELLED && !isValidTransition(booking.getStatus(), newStatus)) {
            throw new ConflictException("Cannot cancel a booking that is " + booking.getStatus());
        }
        validateStatusTransition(booking.getStatus(), newStatus);
        return changeStatus(booking, newStatus, by);
    }

    @Transactional
    public Booking cancel(Long id, User actor) {
        Booking booking = lockedBooking(id);
        requireOwnerOrAdmin(booking, actor);
        CancelledBy by = isAdmin(actor) ? CancelledBy.ADMIN : CancelledBy.CUSTOMER;

        // A second tap (or a retry whose first answer was lost): already done.
        if (alreadyCancelledBy(booking, by)) {
            return booking;
        }

        if (booking.getStatus() == Status.IN_PROGRESS ||
                booking.getStatus() == Status.COMPLETED) {
            throw new ConflictException(
                    "Cannot cancel a booking that is " + booking.getStatus());
        }

        if (booking.getStatus() == Status.CANCELLED) {
            throw new ConflictException("Booking is already cancelled");
        }

        return changeStatus(booking, Status.CANCELLED, by);
    }

    private static boolean alreadyCancelledBy(Booking booking, CancelledBy by) {
        return booking.getStatus() == Status.CANCELLED && booking.getCancelledBy() == by;
    }

    // ─── The worker's own bookings ─────────────────────────────

    @Transactional(readOnly = true)
    public List<MyBookingResponseDto> getOwnAsWorker(User actor) {
        Instant oldest = clock.instant().minus(FINISHED_LISTED_FOR);
        return listingOf(actor)
                .map(listing -> bookingRepository.findOwnOfWorker(listing).stream()
                        .filter(booking -> !isOver(booking.getStatus()) || !endedBefore(booking, oldest))
                        .map(BookingService::toOwnDto).toList())
                .orElseGet(List::of);
    }

    /**
     * Accept (CONFIRMED) or decline (CANCELLED) a PENDING job, start a CONFIRMED
     * one from its scheduled date, or complete one in progress. Only the job's own
     * worker.
     *
     * <p>Idempotent: asking for the status the booking already has (a double tap,
     * or a retry whose answer was lost) answers it unchanged, so two accepts at
     * once both succeed and confirm it once. A decline repeats only over the
     * worker's own decline: a booking the customer cancelled is a 409. The row
     * lock makes every other race end in one winner and a 409.
     */
    @Transactional
    public MyBookingResponseDto moveAsWorker(Long id, Status next, User actor) {
        // Whose it is, before locking: a booking that isn't theirs is never locked.
        // A booking's worker never changes. Counted, not loaded, so that the locked
        // read below sees the row as it then is.
        Long listing = listingOf(actor).orElse(null);
        if (listing == null || !bookingRepository.existsByIdAndWorkerId(id, listing)) {
            if (!bookingRepository.existsById(id)) {
                throw new ResourceNotFoundException("Booking", id);
            }
            throw new AccessDeniedException("Not your booking");
        }
        Booking booking = lockedBooking(id);

        Status current = booking.getStatus();
        boolean repeated = current == next && current != Status.PENDING
                && (next != Status.CANCELLED || booking.getCancelledBy() == CancelledBy.WORKER);
        if (repeated) {
            return toOwnDto(booking);
        }
        // A worker declines a request; a job already accepted is not theirs to cancel.
        boolean cancellingAccepted = next == Status.CANCELLED && current != Status.PENDING;
        if (cancellingAccepted || !isValidTransition(current, next)) {
            throw new ConflictException("Invalid status transition: " + current + " -> " + next);
        }
        if (next == Status.IN_PROGRESS
                && LocalDate.now(clock.withZone(INDIA)).isBefore(booking.getScheduledDate())) {
            throw new ConflictException("This job can't start before " + booking.getScheduledDate());
        }
        return toOwnDto(changeStatus(booking, next, CancelledBy.WORKER));
    }

    private static boolean isOver(Status status) {
        return status == Status.COMPLETED || status == Status.CANCELLED;
    }

    // A job that ended before its end time was recorded counts from its scheduled date.
    private static boolean endedBefore(Booking booking, Instant oldest) {
        Instant ended = booking.getStatus() == Status.COMPLETED
                ? booking.getCompletedAt() : booking.getCancelledAt();
        return ended != null
                ? ended.isBefore(oldest)
                : booking.getScheduledDate().isBefore(LocalDate.ofInstant(oldest, INDIA));
    }

    private static MyBookingResponseDto toOwnDto(Booking b) {
        boolean over = isOver(b.getStatus());
        return new MyBookingResponseDto(b.getId(), b.getCustomer().getName(), b.getSkill().getName(),
                b.getScheduledDate(), b.getDurationDays(), over ? null : b.getAddress(),
                over ? null : b.getNotes(), b.getStatus(), b.getQuotedDailyRate(), b.getQuotedTotal());
    }

    private Optional<Long> listingOf(User actor) {
        return profiles.workerByUserId(actor.getId()).map(WorkerRef::workerListingId);
    }

    private Booking lockedBooking(Long id) {
        return bookingRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", id));
    }

    /** byIfCancelled is recorded only when next is CANCELLED. */
    private Booking changeStatus(Booking booking, Status next, CancelledBy byIfCancelled) {
        Status current = booking.getStatus();
        booking.setStatus(next);
        // Microseconds, the precision of the DATETIME(6) columns.
        if (next == Status.COMPLETED) {
            booking.setCompletedAt(clock.instant().truncatedTo(ChronoUnit.MICROS));
        }
        if (next == Status.CANCELLED) {
            booking.setCancelledAt(clock.instant().truncatedTo(ChronoUnit.MICROS));
            booking.setCancelledBy(byIfCancelled);
        }
        Booking saved = bookingRepository.save(booking);
        log.info("Booking id={} status changed: {} -> {}", booking.getId(), current, next);
        return saved;
    }

    // ─── Paginated queries ─────────────────────────────────────

    @Transactional(readOnly = true)
    public Page<BookingResponseDto> getAllFiltered(Booking.Status status, Pageable pageable, User actor) {
        // Admins see every booking; everyone else sees only their own.
        // (The customer dashboard calls this endpoint as "my bookings".)
        Page<Booking> page = isAdmin(actor)
                ? bookingRepository.findAllFiltered(status, pageable)
                : bookingRepository.findByCustomerEmailFiltered(actor.getEmail(), status, pageable);
        return page.map(this::toDto);
    }

    @Transactional(readOnly = true)
    public Page<BookingResponseDto> getByCustomerPaged(Long customerId, Pageable pageable, User actor) {
        if (!isAdmin(actor)) {
            boolean ownProfile = customerRepository.findById(customerId)
                    .map(c -> owns(actor, c))
                    .orElse(false);
            // Same 403 whether the customer exists or not, so ids can't be probed.
            if (!ownProfile) {
                throw new AccessDeniedException("Cannot view another customer's bookings");
            }
        }
        return bookingRepository.findByCustomerIdPaged(customerId, pageable)
                .map(this::toDto);
    }

    private void requireOwnerOrAdmin(Booking booking, User actor) {
        if (!isAdmin(actor) && !owns(actor, booking.getCustomer())) {
            throw new AccessDeniedException("Not your booking");
        }
    }

    // ─── DTO mapping ───────────────────────────────────────────

    private BookingResponseDto toDto(Booking b) {
        return BookingResponseDto.builder()
                .id(b.getId())
                .customerId(b.getCustomer() != null ? b.getCustomer().getId() : null)
                .customerName(b.getCustomer() != null ? b.getCustomer().getName() : null)
                .workerId(b.getWorker() != null ? b.getWorker().getId() : null)
                .workerName(b.getWorker() != null ? b.getWorker().getName() : null)
                .contractorId(b.getContractor() != null ? b.getContractor().getId() : null)
                .contractorName(b.getContractor() != null ? b.getContractor().getName() : null)
                .skillId(b.getSkill() != null ? b.getSkill().getId() : null)
                .skillName(b.getSkill() != null ? b.getSkill().getName() : null)
                .scheduledDate(b.getScheduledDate())
                .durationDays(b.getDurationDays())
                .address(b.getAddress())
                .notes(b.getNotes())
                .status(b.getStatus())
                .cancelledBy(b.getCancelledBy())
                .quotedDailyRate(b.getQuotedDailyRate())
                .quotedTotal(b.getQuotedTotal())
                .createdAt(b.getCreatedAt())
                .build();
    }

    // ─── Status machine ────────────────────────────────────────

    private void validateStatusTransition(Status current, Status next) {
        if (!isValidTransition(current, next)) {
            throw new IllegalArgumentException(
                    "Invalid status transition: " + current + " -> " + next);
        }
    }

    private boolean isValidTransition(Status current, Status next) {
        return switch (current) {
            case PENDING     -> next == Status.CONFIRMED || next == Status.CANCELLED;
            case CONFIRMED   -> next == Status.IN_PROGRESS || next == Status.CANCELLED;
            case IN_PROGRESS -> next == Status.COMPLETED;
            case COMPLETED, CANCELLED -> false;
        };
    }
}
