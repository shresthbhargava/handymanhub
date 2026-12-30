package com.handymanhub.passport;

import com.handymanhub.passport.model.Passport.EndReason;
import com.handymanhub.passport.repository.PassportRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/** What other modules may do to passports: the withdrawal's revoke. */
@Service
public class Passports {

    private final PassportRepository passports;
    private final Clock clock;

    public Passports(PassportRepository passports, Clock clock) {
        this.passports = passports;
        this.clock = clock;
    }

    /**
     * Every passport of the worker answers not_current from now on, and no
     * passports row names the worker any more. Audit rows never hold a pid
     * (PASSPORT_ISSUED is recorded by the worker's pseudonym), so nothing then
     * links a passport someone was shown to the worker. In the withdrawal's transaction, after it has
     * taken the worker's lock ({@code ConsentRegistry.lockWorker}). Returns how
     * many were still current.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int revokeAllFor(Long workerProfileId) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        int ended = passports.endOpen(workerProfileId, now, EndReason.WITHDRAWN);
        passports.unlink(workerProfileId);
        return ended;
    }
}
