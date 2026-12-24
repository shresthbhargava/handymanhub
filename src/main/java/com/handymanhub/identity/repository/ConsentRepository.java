package com.handymanhub.identity.repository;

import com.handymanhub.identity.model.Consent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;

public interface ConsentRepository extends JpaRepository<Consent, Long> {

    boolean existsByWorkerUserIdAndWithdrawnAtIsNull(Long workerUserId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE Consent c SET c.withdrawnAt = :now "
            + "WHERE c.workerUserId = :workerUserId AND c.withdrawnAt IS NULL")
    void withdrawActive(@Param("workerUserId") Long workerUserId, @Param("now") Instant now);
}
