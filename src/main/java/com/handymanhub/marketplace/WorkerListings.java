package com.handymanhub.marketplace;

import com.handymanhub.marketplace.model.Worker;
import com.handymanhub.marketplace.repository.WorkerRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** What other modules may do to the public worker listings. */
@Service
public class WorkerListings {

    private final WorkerRepository workers;

    public WorkerListings(WorkerRepository workers) {
        this.workers = workers;
    }

    /**
     * Removes what identifies the person and takes the listing off offer. The row
     * stays, because bookings and reviews point at it.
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
    }
}
