package com.handymanhub.identity;

import com.handymanhub.audit.AuditActor;
import com.handymanhub.audit.AuditService;
import com.handymanhub.identity.model.Consent;
import com.handymanhub.identity.repository.ConsentRepository;
import com.handymanhub.identity.repository.UserRepository;
import com.handymanhub.shared.ConflictException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Workers' consent to evidence being collected about them. Nothing may be
 * collected about a worker without an active one.
 */
@Service
public class ConsentRegistry {

    private static final Set<String> LANGUAGES = Set.of("hi", "en");
    private static final Set<User.Role> WITNESS_ROLES = Set.of(User.Role.ADMIN, User.Role.MENTOR);

    private final ConsentRepository consents;
    private final UserRepository users;
    private final AuditService auditService;
    private final Clock clock;
    private final String currentVersion;

    public ConsentRegistry(ConsentRepository consents,
                           UserRepository users,
                           AuditService auditService,
                           Clock clock,
                           @Value("${consent.current-version}") String currentVersion) {
        this.consents = consents;
        this.users = users;
        this.auditService = auditService;
        this.clock = clock;
        this.currentVersion = currentVersion;
    }

    /**
     * Records a consent and returns its id. {@code witnessUserId} is required for
     * WITNESSED and must be null for SELF.
     */
    // READ_COMMITTED so the active-consent check, made after the lock is granted,
    // sees what the previous lock holder committed.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Long record(Long workerUserId, String version, String language, ConsentMethod method,
                       Long witnessUserId) {
        // Locked until commit, so two requests for one worker can't both see
        // "no active consent" and both insert.
        User worker = users.findByIdForUpdate(workerUserId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown worker"));
        if (worker.getRole() != User.Role.WORKER) {
            throw new IllegalArgumentException("Consent can only be recorded for a worker");
        }
        if (!currentVersion.equals(version)) {
            throw new IllegalArgumentException("Consent version must be " + currentVersion);
        }
        if (language == null || !LANGUAGES.contains(language)) {
            throw new IllegalArgumentException("Consent language must be hi or en");
        }
        User consenter = consenter(worker, method, witnessUserId);
        if (consents.existsByWorkerUserIdAndWithdrawnAtIsNull(workerUserId)) {
            throw new ConflictException("Worker already has active consent");
        }

        Consent consent = consents.save(new Consent(
                workerUserId, version, language, method, witnessUserId, now()));
        auditService.record(new AuditActor(consenter.getId(), consenter.getRole().name()),
                "CONSENT_RECORDED", "consent", String.valueOf(consent.getId()),
                Map.of("version", version, "language", language, "method", method.name()));
        return consent.getId();
    }

    @Transactional(readOnly = true)
    public boolean hasActiveConsent(Long workerUserId) {
        return consents.existsByWorkerUserIdAndWithdrawnAtIsNull(workerUserId);
    }

    /**
     * The version of the worker's active consent, if they have one. A feature
     * that only some versions' text covers checks it, holding the worker's lock
     * where it adds data.
     */
    @Transactional(readOnly = true)
    public Optional<String> activeVersion(Long workerUserId) {
        return consents.findFirstByWorkerUserIdAndWithdrawnAtIsNullOrderByGivenAtDescIdDesc(workerUserId)
                .map(Consent::getVersion);
    }

    /**
     * Locks the worker's users row until the caller's transaction ends. Taken
     * before checking consent by whoever adds data about a worker, and by a
     * withdrawal, so that neither can pass the other unseen. The caller's
     * transaction must be READ_COMMITTED for its later reads to see what the
     * previous holder committed.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockWorker(Long workerUserId) {
        users.findByIdForUpdate(workerUserId)
                .orElseThrow(() -> new IllegalStateException("No user " + workerUserId));
    }

    /** How many consents were withdrawn from {@code from} (inclusive) to {@code to} (exclusive). */
    @Transactional(readOnly = true)
    public long withdrawalsBetween(Instant from, Instant to) {
        return consents.countByWithdrawnAtGreaterThanEqualAndWithdrawnAtLessThan(from, to);
    }

    /** Ends the active consent, if there is one. Not audited here: the caller records why. */
    @Transactional
    public void withdraw(Long workerUserId) {
        consents.withdrawActive(workerUserId, now());
    }

    /** Who is attesting to this consent: the witness, or the worker themselves. */
    private User consenter(User worker, ConsentMethod method, Long witnessUserId) {
        if (method == null) {
            throw new IllegalArgumentException("Consent method is required");
        }
        if (method == ConsentMethod.SELF) {
            if (witnessUserId != null) {
                throw new IllegalArgumentException("A self consent has no witness");
            }
            return worker;
        }
        if (witnessUserId == null) {
            throw new IllegalArgumentException("A witnessed consent needs a witness");
        }
        if (witnessUserId.equals(worker.getId())) {
            throw new IllegalArgumentException("The witness cannot be the worker");
        }
        User witness = users.findById(witnessUserId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown witness"));
        if (!WITNESS_ROLES.contains(witness.getRole())) {
            throw new IllegalArgumentException("The witness must be an admin or a mentor");
        }
        return witness;
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
