package com.handymanhub.marketplace;

import com.handymanhub.marketplace.model.Booking;
import com.handymanhub.marketplace.model.Booking.Status;
import com.handymanhub.marketplace.model.Worker;
import com.handymanhub.marketplace.repository.BookingRepository;
import com.handymanhub.marketplace.repository.ReviewRepository;
import com.handymanhub.marketplace.repository.WorkerRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;

/** What other modules may do to the public worker listings. */
@Service
public class WorkerListings {

    private final WorkerRepository workers;
    private final ReviewRepository reviews;
    private final BookingRepository bookings;
    private final Clock clock;

    public WorkerListings(WorkerRepository workers, ReviewRepository reviews, BookingRepository bookings,
                          Clock clock) {
        this.workers = workers;
        this.reviews = reviews;
        this.bookings = bookings;
        this.clock = clock;
    }

    /**
     * Cancels the listing's open bookings. The listing is locked first, as booking
     * it does, so that no new one slips in behind this; anonymise must follow in
     * the same transaction, so that the next attempt finds it unavailable.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void cancelOpenBookings(Long listingId) {
        workers.findByIdForUpdate(listingId)
                .orElseThrow(() -> new IllegalStateException("No worker listing " + listingId));
        for (Booking booking : bookings.findOfWorkerForUpdate(listingId,
                List.of(Status.PENDING, Status.CONFIRMED, Status.IN_PROGRESS))) {
            booking.setStatus(Status.CANCELLED);
            booking.setCancelledAt(clock.instant().truncatedTo(ChronoUnit.MICROS));
        }
    }

    /**
     * Removes what identifies the person, erases what customers wrote about them
     * and hides the listing from the public. The row stays, because bookings and
     * reviews point at it.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void anonymise(Long listingId) {
        Worker worker = workers.findById(listingId)
                .orElseThrow(() -> new IllegalStateException("No worker listing " + listingId));
        worker.setName("Withdrawn participant");
        // The column is required and unique, so it gets a value that is no phone number.
        worker.setPhone("wd-" + listingId);
        worker.setPincode(null);
        worker.setAvailable(false);
        if (worker.getWithdrawnAt() == null) {
            worker.setWithdrawnAt(clock.instant().truncatedTo(ChronoUnit.MICROS));
        }
        reviews.eraseComments(listingId);
    }
}
