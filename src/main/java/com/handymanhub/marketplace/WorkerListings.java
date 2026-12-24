package com.handymanhub.marketplace;

import com.handymanhub.marketplace.model.Worker;
import com.handymanhub.marketplace.repository.ReviewRepository;
import com.handymanhub.marketplace.repository.WorkerRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.temporal.ChronoUnit;

/** What other modules may do to the public worker listings. */
@Service
public class WorkerListings {

    private final WorkerRepository workers;
    private final ReviewRepository reviews;
    private final Clock clock;

    public WorkerListings(WorkerRepository workers, ReviewRepository reviews, Clock clock) {
        this.workers = workers;
        this.reviews = reviews;
        this.clock = clock;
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
