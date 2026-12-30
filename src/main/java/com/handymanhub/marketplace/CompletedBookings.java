package com.handymanhub.marketplace;

import com.handymanhub.marketplace.model.Booking;
import com.handymanhub.marketplace.repository.BookingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Other modules' read access to finished jobs. Callers decide who may see one. */
@Service
@Transactional(readOnly = true)
public class CompletedBookings {

    private final BookingRepository bookings;

    public CompletedBookings(BookingRepository bookings) {
        this.bookings = bookings;
    }

    /** The listing's jobs completed at or after since, the latest first. */
    public List<CompletedBooking> forWorker(Long workerListingId, Instant since) {
        return bookings.findCompletedOfWorker(workerListingId, Booking.Status.COMPLETED, since).stream()
                .map(CompletedBookings::view).toList();
    }

    /** Any booking, whatever its status. */
    public Optional<CompletedBooking> byId(Long id) {
        return bookings.findById(id).map(CompletedBookings::view);
    }

    private static CompletedBooking view(Booking b) {
        return new CompletedBooking(b.getId(), b.getWorker() == null ? null : b.getWorker().getId(),
                b.getSkill().getTradeId(), b.getCompletedAt(), b.getStatus().name(), b.getSkill().getName(),
                b.getScheduledDate());
    }
}
