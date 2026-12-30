package com.handymanhub.passport;

import com.handymanhub.passport.repository.PassportRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** What other modules may do to passports: the withdrawal's revoke. */
@Service
public class Passports {

    private final PassportRepository passports;

    public Passports(PassportRepository passports) {
        this.passports = passports;
    }

    /**
     * Deletes every passport of the worker, so each answers not_current from
     * now on, as an unknown pid does. Deleted, not ended: an ended row keeps
     * issued_at (the token's iat) and ended_at (next to the withdrawal's audit
     * row), and joining on those times would link a passport someone was
     * shown to the worker. Passport audit rows are by the system, with counts
     * only, so they link nothing either. In the withdrawal's transaction, after
     * it has taken the worker's lock ({@code ConsentRegistry.lockWorker}).
     * Returns how many were still current.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int revokeAllFor(Long workerProfileId) {
        int open = passports.countOpen(workerProfileId);
        passports.deleteAllOf(workerProfileId);
        return open;
    }
}
