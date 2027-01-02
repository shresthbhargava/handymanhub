package com.handymanhub.marketplace.service;

import com.handymanhub.audit.AuditActor;
import com.handymanhub.audit.AuditService;
import com.handymanhub.identity.User;
import com.handymanhub.marketplace.dto.response.AdminProblemReportDto;
import com.handymanhub.marketplace.dto.response.MyProblemReportDto;
import com.handymanhub.marketplace.model.Booking;
import com.handymanhub.marketplace.model.Customer;
import com.handymanhub.marketplace.model.ProblemReport;
import com.handymanhub.marketplace.model.ProblemReport.Category;
import com.handymanhub.marketplace.model.ProblemReport.Status;
import com.handymanhub.marketplace.repository.BookingRepository;
import com.handymanhub.marketplace.repository.CustomerRepository;
import com.handymanhub.marketplace.repository.ProblemReportRepository;
import com.handymanhub.shared.PerUserRateLimit;
import com.handymanhub.shared.ResourceNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.handymanhub.marketplace.service.Ownership.owns;

/**
 * Problems customers report, perhaps about one of their own bookings. The
 * customer reads their own and where each stands; an admin reads them all and
 * moves them between OPEN, REVIEWING and RESOLVED, each move audited with the
 * two statuses only. The description is never logged, audited, or put in an
 * exception message.
 */
@Service
public class ProblemReportService {

    private static final Logger log = LoggerFactory.getLogger(ProblemReportService.class);

    public static final int DESCRIPTION_MIN = 10;
    public static final int DESCRIPTION_MAX = 1000;
    private static final int SHOWN = 200;

    private final ProblemReportRepository reports;
    private final CustomerRepository customers;
    private final BookingRepository bookings;
    private final AuditService audit;
    private final Clock clock;
    private final PerUserRateLimit sends;

    public ProblemReportService(ProblemReportRepository reports, CustomerRepository customers,
                                BookingRepository bookings, AuditService audit, Clock clock,
                                @Value("${app.problem-reports.max-per-window:5}") int maxPerWindow,
                                @Value("${app.problem-reports.window-minutes:60}") int windowMinutes) {
        this.reports = reports;
        this.customers = customers;
        this.bookings = bookings;
        this.audit = audit;
        this.clock = clock;
        this.sends = new PerUserRateLimit(clock, maxPerWindow, Duration.ofMinutes(windowMinutes), "problem reports");
    }

    @Transactional
    public MyProblemReportDto report(User actor, Long bookingId, Category category, String description) {
        Customer customer = CustomerOf.of(customers, actor);
        String text = description == null ? "" : description.strip();
        if (category == null) {
            throw new IllegalArgumentException("Category is required");
        }
        if (text.length() < DESCRIPTION_MIN || text.length() > DESCRIPTION_MAX) {
            throw new IllegalArgumentException("Description must be " + DESCRIPTION_MIN + " to "
                    + DESCRIPTION_MAX + " characters");
        }
        if (bookingId != null) {
            // Only about one of their own bookings: another's answers like none.
            bookings.findById(bookingId)
                    .filter(b -> owns(actor, b.getCustomer()))
                    .orElseThrow(() -> new ResourceNotFoundException("Booking", bookingId));
        }
        sends.allow(actor.getId());
        ProblemReport saved = reports.save(new ProblemReport(customer.getId(), bookingId, category, text, now()));
        // That a report came in, and its category: never what it says.
        log.info("Problem reported id={} customerId={} bookingId={} category={}",
                saved.getId(), customer.getId(), bookingId, category);
        return toMine(saved);
    }

    @Transactional(readOnly = true)
    public List<MyProblemReportDto> mine(User actor) {
        Long customerId = CustomerOf.id(customers, actor);
        return reports.findByCustomerIdOrderByIdDesc(customerId, PageRequest.of(0, SHOWN)).stream()
                .map(ProblemReportService::toMine).toList();
    }

    @Transactional(readOnly = true)
    public List<AdminProblemReportDto> all(Status status) {
        List<ProblemReport> found = reports.findNewestFirst(status, PageRequest.of(0, SHOWN));
        Map<Long, Customer> byCustomer = customers.findAllById(
                        found.stream().map(ProblemReport::getCustomerId).distinct().toList()).stream()
                .collect(Collectors.toMap(Customer::getId, Function.identity()));
        Map<Long, Booking> byBooking = bookings.findAllById(
                        found.stream().map(ProblemReport::getBookingId).filter(Objects::nonNull).distinct().toList())
                .stream().collect(Collectors.toMap(Booking::getId, Function.identity()));
        return found.stream().map(r -> toAdmin(r, byCustomer.get(r.getCustomerId()),
                r.getBookingId() == null ? null : byBooking.get(r.getBookingId()))).toList();
    }

    @Transactional
    public AdminProblemReportDto move(Long id, Status next, User actor) {
        if (next == null) {
            throw new IllegalArgumentException("Status is required");
        }
        ProblemReport report = reports.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Problem report", id));
        Status from = report.getStatus();
        if (from != next) {
            report.moveTo(next, now());
            reports.save(report);
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("from", from.name());
            details.put("to", next.name());
            audit.record(new AuditActor(actor.getId(), actor.getRole().name()), "PROBLEM_REPORT_STATUS_CHANGED",
                    "problem_report", String.valueOf(id), details);
            log.info("Problem report moved id={} from={} to={}", id, from, next);
        }
        Customer customer = customers.findById(report.getCustomerId()).orElse(null);
        Booking booking = report.getBookingId() == null ? null : bookings.findById(report.getBookingId()).orElse(null);
        return toAdmin(report, customer, booking);
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static MyProblemReportDto toMine(ProblemReport r) {
        return new MyProblemReportDto(r.getId(), r.getBookingId(), r.getCategory(), r.getDescription(),
                r.getStatus(), r.getCreatedAt(), r.getUpdatedAt());
    }

    private static AdminProblemReportDto toAdmin(ProblemReport r, Customer customer, Booking booking) {
        String worker = booking == null ? null
                : booking.getWorker() != null ? booking.getWorker().getName()
                : booking.getContractor() != null ? booking.getContractor().getName() : null;
        return new AdminProblemReportDto(r.getId(), r.getBookingId(), customer == null ? null : customer.getName(),
                worker, booking == null || booking.getSkill() == null ? null : booking.getSkill().getName(),
                r.getCategory(), r.getDescription(), r.getStatus(), r.getCreatedAt(), r.getUpdatedAt());
    }
}
