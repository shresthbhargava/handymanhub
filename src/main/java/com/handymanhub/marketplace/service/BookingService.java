package com.handymanhub.marketplace.service;


import com.handymanhub.marketplace.dto.response.BookingResponseDto;
import com.handymanhub.shared.ResourceNotFoundException;
import com.handymanhub.marketplace.model.Booking;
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
import com.handymanhub.identity.User;
import org.springframework.security.access.AccessDeniedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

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

    public BookingService(BookingRepository bookingRepository,
                          CustomerRepository customerRepository,
                          WorkerRepository workerRepository,
                          ContractorRepository contractorRepository,
                          SkillRepository skillRepository,
                          ListingVisibility visibility) {
        this.bookingRepository = bookingRepository;
        this.customerRepository = customerRepository;
        this.workerRepository = workerRepository;
        this.contractorRepository = contractorRepository;
        this.skillRepository = skillRepository;
        this.visibility = visibility;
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

    // READ_COMMITTED: after waiting on the worker lock, the overlap query must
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

            int days = durationDays != null ? durationDays : 1;
            LocalDate newEnd = scheduledDate.plusDays(days - 1);
            List<Booking> nearby = bookingRepository.findActiveWorkerBookingsStartingBetween(
                    workerId, scheduledDate.minusDays(MAX_DURATION_DAYS - 1), newEnd, Status.CANCELLED);

            // Two date ranges overlap when each one starts before the other ends.
            for (Booking existing : nearby) {
                LocalDate existingStart = existing.getScheduledDate();
                LocalDate existingEnd = existingStart.plusDays(existing.getDurationDays() - 1);
                boolean overlaps = !existingStart.isAfter(newEnd) && !existingEnd.isBefore(scheduledDate);
                if (overlaps) {
                    LocalDate clashDay = existingStart.isAfter(scheduledDate) ? existingStart : scheduledDate;
                    throw new IllegalArgumentException(
                            "Worker id=" + workerId + " is already booked on " + clashDay);
                }
            }
        }

        Contractor contractor = null;
        if (contractorId != null) {
            contractor = contractorRepository.findById(contractorId)
                    .orElseThrow(() -> new ResourceNotFoundException("Contractor", contractorId));

            if (!contractor.getVerified()) {
                throw new IllegalArgumentException(
                        "Contractor id=" + contractorId + " is not verified yet");
            }
        }

        Booking booking = Booking.builder()
                .customer(customer)
                .worker(worker)
                .contractor(contractor)
                .skill(skill)
                .scheduledDate(scheduledDate)
                .durationDays(durationDays != null ? durationDays : 1)
                .address(address)
                .notes(notes)
                .status(Status.PENDING)
                .build();

        Booking saved = bookingRepository.save(booking);
        log.info("Booking created id={} status=PENDING", saved.getId());
        return saved;
    }

    @Transactional
    public Booking updateStatus(Long id, Status newStatus, User actor) {
        Booking booking = bookingRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", id));

        // Workers have no accounts yet, so only an admin can confirm, start or
        // complete a booking. A customer may only cancel their own. Otherwise a
        // customer could mark their own booking COMPLETED and review it.
        if (!isAdmin(actor)) {
            requireOwnerOrAdmin(booking, actor);
            if (newStatus != Status.CANCELLED) {
                throw new AccessDeniedException("Customers can only cancel bookings");
            }
        }

        Status current = booking.getStatus();
        validateStatusTransition(current, newStatus);

        booking.setStatus(newStatus);
        Booking saved = bookingRepository.save(booking);
        log.info("Booking id={} status changed: {} -> {}", id, current, newStatus);
        return saved;
    }

    @Transactional
    public Booking cancel(Long id, User actor) {
        Booking booking = bookingRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", id));
        requireOwnerOrAdmin(booking, actor);

        if (booking.getStatus() == Status.IN_PROGRESS ||
                booking.getStatus() == Status.COMPLETED) {
            throw new IllegalArgumentException(
                    "Cannot cancel a booking that is " + booking.getStatus());
        }

        if (booking.getStatus() == Status.CANCELLED) {
            throw new IllegalArgumentException("Booking is already cancelled");
        }

        booking.setStatus(Status.CANCELLED);
        Booking saved = bookingRepository.save(booking);
        log.info("Booking id={} cancelled", id);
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
                .build();
    }

    // ─── Status machine ────────────────────────────────────────

    private void validateStatusTransition(Status current, Status next) {
        boolean valid = switch (current) {
            case PENDING     -> next == Status.CONFIRMED || next == Status.CANCELLED;
            case CONFIRMED   -> next == Status.IN_PROGRESS || next == Status.CANCELLED;
            case IN_PROGRESS  -> next == Status.COMPLETED;
            case COMPLETED    -> false;
            case CANCELLED    -> false;
        };

        if (!valid) {
            throw new IllegalArgumentException(
                    "Invalid status transition: " + current + " -> " + next);
        }
    }
}