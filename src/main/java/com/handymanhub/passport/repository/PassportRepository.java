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

    /** After a withdrawal no passport row names the worker. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE Passport p SET p.workerProfileId = NULL WHERE p.workerProfileId = :workerProfileId")
    int unlink(@Param("workerProfileId") Long workerProfileId);
}
