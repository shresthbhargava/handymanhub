package com.handymanhub.identity.repository;

import com.handymanhub.identity.model.Consent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ConsentRepository extends JpaRepository<Consent, Long> {

    // Active means neither withdrawn nor superseded.
    boolean existsByWorkerUserIdAndWithdrawnAtIsNullAndSupersededAtIsNull(Long workerUserId);

    // First, not the only one: no constraint stops a second active row.
    Optional<Consent> findFirstByWorkerUserIdAndWithdrawnAtIsNullAndSupersededAtIsNullOrderByGivenAtDescIdDesc(
            Long workerUserId);

    // Oldest first, so that a caller keeping the last per worker keeps the newest.
    List<Consent> findByWorkerUserIdInAndWithdrawnAtIsNullAndSupersededAtIsNullOrderByGivenAtAscIdAsc(
            Collection<Long> workerUserIds);

    long countByWithdrawnAtGreaterThanEqualAndWithdrawnAtLessThan(Instant from, Instant to);

    // Not clearAutomatically: a withdrawal calls this in a transaction whose
    // other entities must stay managed.
    @Modifying(flushAutomatically = true)
    @Query("UPDATE Consent c SET c.withdrawnAt = :now "
            + "WHERE c.workerUserId = :workerUserId AND c.withdrawnAt IS NULL AND c.supersededAt IS NULL")
    void withdrawActive(@Param("workerUserId") Long workerUserId, @Param("now") Instant now);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE Consent c SET c.supersededAt = :now "
            + "WHERE c.workerUserId = :workerUserId AND c.withdrawnAt IS NULL AND c.supersededAt IS NULL")
    void supersedeActive(@Param("workerUserId") Long workerUserId, @Param("now") Instant now);
}
