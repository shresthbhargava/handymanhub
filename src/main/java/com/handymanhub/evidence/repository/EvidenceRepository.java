package com.handymanhub.evidence.repository;

import com.handymanhub.evidence.model.Evidence;
import com.handymanhub.evidence.model.EvidenceStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EvidenceRepository extends JpaRepository<Evidence, UUID> {

    /** Reads the row and holds a write lock on it until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM Evidence e WHERE e.id = :id")
    Optional<Evidence> findByIdForUpdate(@Param("id") UUID id);

    /** Reads the row and holds a shared lock on it until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("SELECT e FROM Evidence e WHERE e.id = :id")
    Optional<Evidence> findByIdForShare(@Param("id") UUID id);

    /** All of one worker's items, write-locked until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM Evidence e WHERE e.workerProfileId = :workerProfileId ORDER BY e.id")
    List<Evidence> findByWorkerProfileIdForUpdate(@Param("workerProfileId") Long workerProfileId);

    boolean existsByBookingIdAndStatus(Long bookingId, EvidenceStatus status);

    boolean existsByBookingIdAndStatusNot(Long bookingId, EvidenceStatus status);

    // The id only: the row is then read under a lock, and must not already be
    // held, stale, by the persistence context. A withdrawn item holds none.
    @Query("SELECT e.id FROM Evidence e WHERE e.bookingId = :bookingId AND e.status <> "
            + "com.handymanhub.evidence.model.EvidenceStatus.WITHDRAWN")
    Optional<UUID> findIdHoldingBooking(@Param("bookingId") Long bookingId);

    List<Evidence> findByWorkerProfileIdOrderByServerReceivedAtDescIdAsc(Long workerProfileId);

    List<Evidence> findByWorkerProfileIdAndStatusOrderBySubmittedAtAscIdAsc(Long workerProfileId,
                                                                           EvidenceStatus status);

    long countBySubmittedAtGreaterThanEqualAndSubmittedAtLessThan(Instant from, Instant to);

    long countByStatusAndServerReceivedAtBefore(EvidenceStatus status, Instant before);

    @Query("SELECT e.id FROM Evidence e WHERE e.status = :status ORDER BY e.submittedAt, e.id")
    List<UUID> findIdsByStatus(@Param("status") EvidenceStatus status);

    /** An item's id and its worker's profile id. */
    interface ItemWorker {
        UUID getId();

        Long getWorkerProfileId();
    }

    @Query("SELECT e.id AS id, e.workerProfileId AS workerProfileId FROM Evidence e WHERE e.status = :status")
    List<ItemWorker> findWorkersByStatus(@Param("status") EvidenceStatus status);
}
