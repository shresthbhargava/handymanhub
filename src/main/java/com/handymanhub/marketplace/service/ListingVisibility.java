package com.handymanhub.marketplace.service;

import com.handymanhub.identity.ProfileDirectory;
import com.handymanhub.marketplace.model.Worker;
import com.handymanhub.marketplace.repository.WorkerRepository;
import com.handymanhub.shared.ResourceNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

/**
 * Which marketplace listings a caller may see.
 *
 * <p>A listing a worker profile links to belongs to a pilot participant and is
 * private: to anyone but an admin it answers exactly like an unknown id, on
 * every by-id read and on the booking path, and the lists leave it out. A
 * withdrawn listing answers like an unknown id to everyone, as before.
 */
@Component
public class ListingVisibility {

    private final WorkerRepository workerRepository;
    private final ProfileDirectory profiles;

    public ListingVisibility(WorkerRepository workerRepository, ProfileDirectory profiles) {
        this.workerRepository = workerRepository;
        this.profiles = profiles;
    }

    /** The listing, if the current caller may see it; otherwise the 404 an unknown id gets. */
    @Transactional(readOnly = true)
    public Worker publicListing(Long id) {
        return workerRepository.findById(id)
                .filter(worker -> worker.getWithdrawnAt() == null)
                .filter(worker -> callerIsAdmin() || !profiles.isLinkedListing(worker.getId()))
                .orElseThrow(() -> notFound(id));
    }

    /** Whether a non-admin must be told this listing does not exist. */
    public boolean hiddenFromNonAdmins(Worker worker) {
        return worker.getWithdrawnAt() != null || profiles.isLinkedListing(worker.getId());
    }

    /** The listing ids the lists leave out for the current caller: none for an admin. */
    public Set<Long> hiddenFromCaller() {
        return callerIsAdmin() ? Set.of() : profiles.linkedListingIds();
    }

    /** Exactly what an unknown listing id answers. */
    public static ResourceNotFoundException notFound(Long id) {
        return new ResourceNotFoundException("Worker", id);
    }

    private static boolean callerIsAdmin() {
        Authentication caller = SecurityContextHolder.getContext().getAuthentication();
        return caller != null && caller.getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals("ROLE_ADMIN"));
    }
}
