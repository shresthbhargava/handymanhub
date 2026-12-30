package com.handymanhub.marketplace.repository;

import com.handymanhub.marketplace.model.Booking;
import com.handymanhub.marketplace.model.Booking.Status;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface BookingRepository extends JpaRepository<Booking, Long> {

    long countByStatus(Booking.Status status);

    // SELECT ... FOR UPDATE on the booking row: every status change takes it, so
    // that two of them can't both act on the same old status.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM Booking b WHERE b.id = :id")
    Optional<Booking> findByIdForUpdate(@Param("id") Long id);

    // The worker's bookings in these statuses, locked like findByIdForUpdate.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM Booking b WHERE b.worker.id = :workerId AND b.status IN :statuses")
    List<Booking> findOfWorkerForUpdate(@Param("workerId") Long workerId,
                                        @Param("statuses") Collection<Status> statuses);

    boolean existsByIdAndWorkerId(Long id, Long workerId);

    @Query("SELECT b FROM Booking b " +
           "JOIN FETCH b.worker " +
           "JOIN FETCH b.skill " +
           "WHERE b.worker.id = :workerId AND b.status = :status AND b.completedAt >= :since " +
           "ORDER BY b.completedAt DESC, b.id DESC")
    List<Booking> findCompletedOfWorker(@Param("workerId") Long workerId,
                                        @Param("status") Status status,
                                        @Param("since") Instant since);

    @Query("SELECT b FROM Booking b " +
           "JOIN FETCH b.customer " +
           "JOIN FETCH b.worker " +
           "JOIN FETCH b.skill " +
           "WHERE b.worker.id = :workerId " +
           "ORDER BY b.scheduledDate DESC, b.id DESC")
    List<Booking> findOwnOfWorker(@Param("workerId") Long workerId);

    // Old List methods
    List<Booking> findByCustomerId(Long customerId);
    List<Booking> findByWorkerId(Long workerId);


    // Non-cancelled bookings for a worker that START inside [from, to].
    // Callers pass a window wide enough to catch multi-day bookings that began
    // earlier, then check the exact overlap in Java (end = start + days - 1).
    @Query("SELECT b FROM Booking b " +
            "WHERE b.worker.id = :workerId " +
            "AND b.status != :cancelled " +
            "AND b.scheduledDate BETWEEN :from AND :to")
    List<Booking> findActiveWorkerBookingsStartingBetween(@Param("workerId") Long workerId,
                                                          @Param("from") LocalDate from,
                                                          @Param("to") LocalDate to,
                                                          @Param("cancelled") Status cancelled);

    // The same for a contractor's bookings.
    @Query("SELECT b FROM Booking b " +
            "WHERE b.contractor.id = :contractorId " +
            "AND b.status != :cancelled " +
            "AND b.scheduledDate BETWEEN :from AND :to")
    List<Booking> findActiveContractorBookingsStartingBetween(@Param("contractorId") Long contractorId,
                                                              @Param("from") LocalDate from,
                                                              @Param("to") LocalDate to,
                                                              @Param("cancelled") Status cancelled);

    @Query("SELECT COALESCE(SUM(w.dailyRate * b.durationDays), 0) " +
            "FROM Booking b JOIN b.worker w " +
            "WHERE b.status = 'COMPLETED'")
    Long calculateCompletedRevenue();

    // Paginated methods
    @EntityGraph(attributePaths = {"customer", "skill", "worker", "contractor"})
    Page<Booking> findAll(Pageable pageable);

    Page<Booking> findByWorkerId(Long workerId, Pageable pageable);

    @Query("SELECT b FROM Booking b " +
           "LEFT JOIN FETCH b.customer " +
           "LEFT JOIN FETCH b.worker " +
           "LEFT JOIN FETCH b.contractor " +
           "LEFT JOIN FETCH b.skill " +
           "WHERE (:status IS NULL OR b.status = :status)")
    Page<Booking> findAllFiltered(@Param("status") Booking.Status status,
                                  Pageable pageable);

    @Query("SELECT b FROM Booking b " +
           "LEFT JOIN FETCH b.customer " +
           "LEFT JOIN FETCH b.worker " +
           "LEFT JOIN FETCH b.contractor " +
           "LEFT JOIN FETCH b.skill " +
           "WHERE b.customer.id = :customerId")
    Page<Booking> findByCustomerIdPaged(@Param("customerId") Long customerId,
                                        Pageable pageable);

    @Query(value = "SELECT b FROM Booking b " +
                   "JOIN FETCH b.customer c " +
                   "LEFT JOIN FETCH b.worker " +
                   "LEFT JOIN FETCH b.contractor " +
                   "LEFT JOIN FETCH b.skill " +
                   "WHERE LOWER(c.email) = LOWER(:email) " +
                   "AND (:status IS NULL OR b.status = :status)",
           countQuery = "SELECT COUNT(b) FROM Booking b JOIN b.customer c " +
                        "WHERE LOWER(c.email) = LOWER(:email) " +
                        "AND (:status IS NULL OR b.status = :status)")
    Page<Booking> findByCustomerEmailFiltered(@Param("email") String email,
                                              @Param("status") Booking.Status status,
                                              Pageable pageable);

    Page<Booking> findByStatus(Booking.Status status, Pageable pageable);

    Page<Booking> findByCustomerId(Long customerId, Pageable pageable);
}