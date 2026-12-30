package com.handymanhub.passport.repository;

import com.handymanhub.passport.model.Passport;
import com.handymanhub.passport.model.Passport.EndReason;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;

public interface PassportRepository extends JpaRepository<Passport, String> {

    /** Ends the worker's passports that have not ended yet; returns how many. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE Passport p SET p.endedAt = :now, p.endReason = :reason "
            + "WHERE p.workerProfileId = :workerProfileId AND p.endedAt IS NULL")
    int endOpen(@Param("workerProfileId") Long workerProfileId, @Param("now") Instant now,
                @Param("reason") EndReason reason);

    /**
     * A withdrawal deletes the worker's passports: an ended row would keep its
     * times, which other rows could link back to the worker. Returns how many.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM Passport p WHERE p.workerProfileId = :workerProfileId")
    int deleteAllOf(@Param("workerProfileId") Long workerProfileId);

    /** How many of the worker's passports have not ended. */
    @Query("SELECT COUNT(p) FROM Passport p WHERE p.workerProfileId = :workerProfileId AND p.endedAt IS NULL")
    int countOpen(@Param("workerProfileId") Long workerProfileId);
}
