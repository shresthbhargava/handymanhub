package com.handymanhub.pilot.service;

import com.handymanhub.assessment.AssessmentErasure;
import com.handymanhub.assessment.AssignmentCancellation;
import com.handymanhub.audit.AuditActor;
import com.handymanhub.audit.AuditService;
import com.handymanhub.evidence.EvidenceWithdrawal;
import com.handymanhub.identity.AccountErasure;
import com.handymanhub.identity.ConsentRegistry;
import com.handymanhub.identity.ProfileDirectory;
import com.handymanhub.identity.User;
import com.handymanhub.identity.WorkerRef;
import com.handymanhub.marketplace.WorkerListings;
import com.handymanhub.passport.Passports;
import com.handymanhub.pilot.repository.PracticalTestRepository;
import com.handymanhub.shared.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Carries out a participant's withdrawal across the modules that hold their data. */
@Service
public class ConsentWithdrawalService {

    private final ProfileDirectory profiles;
    private final ConsentRegistry consents;
    private final AccountErasure accounts;
    private final WorkerListings listings;
    private final EvidenceWithdrawal evidence;
    private final AssignmentCancellation assignments;
    private final AssessmentErasure assessments;
    private final PracticalTestRepository practicalTests;
    private final Passports passports;
    private final AuditService audit;

    public ConsentWithdrawalService(ProfileDirectory profiles, ConsentRegistry consents, AccountErasure accounts,
                                    WorkerListings listings, EvidenceWithdrawal evidence,
                                    AssignmentCancellation assignments, AssessmentErasure assessments,
                                    PracticalTestRepository practicalTests, Passports passports,
                                    AuditService audit) {
        this.profiles = profiles;
        this.consents = consents;
        this.accounts = accounts;
        this.listings = listings;
        this.evidence = evidence;
        this.assignments = assignments;
        this.assessments = assessments;
        this.practicalTests = practicalTests;
        this.passports = passports;
        this.audit = audit;
    }

    /** All of it or none of it. Repeating it is safe and changes nothing more. */
    // Locks, in this order: the worker's users row, their evidence, its
    // assignments, their listing, its open bookings. READ_COMMITTED so that what follows the first lock sees what
    // its previous holder committed.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void withdraw(User admin, Long workerProfileId) {
        WorkerRef worker = profiles.workerByProfileId(workerProfileId)
                .orElseThrow(() -> new ResourceNotFoundException("Worker profile", workerProfileId));
        consents.lockWorker(worker.userId());
        boolean consented = consents.hasActiveConsent(worker.userId());
        // After the lock, so no passport can be issued past the withdrawal. A
        // passport someone was already shown stays signed; status says not current.
        passports.revokeAllFor(workerProfileId);

        List<UUID> withdrawn = evidence.withdrawAllOf(workerProfileId);
        int cancelled = assignments.cancelOpenFor(withdrawn);
        assessments.eraseFreeText(withdrawn);
        practicalTests.eraseNotes(workerProfileId);
        consents.withdraw(worker.userId());
        boolean erased = accounts.erase(worker.userId());
        listings.cancelOpenBookings(worker.workerListingId());
        listings.anonymise(worker.workerListingId());

        if (consented || erased || !withdrawn.isEmpty() || cancelled > 0) {
            // The entity is the worker's account, so by pseudonym only.
            audit.record(new AuditActor(admin.getId(), admin.getRole().name()), "CONSENT_WITHDRAWN",
                    "user", audit.workerPseudonym(worker.userId()),
                    Map.of("evidenceWithdrawn", withdrawn.size(), "assignmentsCancelled", cancelled));
        }
    }
}
