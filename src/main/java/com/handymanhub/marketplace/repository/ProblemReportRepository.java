package com.handymanhub.marketplace.repository;

import com.handymanhub.marketplace.model.ProblemReport;
import com.handymanhub.marketplace.model.ProblemReport.Status;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.util.List;
import java.util.Optional;

public interface ProblemReportRepository extends JpaRepository<ProblemReport, Long> {

    /** The customer's own reports, the newest first. */
    List<ProblemReport> findByCustomerIdOrderByIdDesc(Long customerId, Pageable pageable);

    /** Every report, or those with this status, the newest first. */
    @Query("SELECT r FROM ProblemReport r WHERE (:status IS NULL OR r.status = :status) ORDER BY r.id DESC")
    List<ProblemReport> findNewestFirst(@Param("status") Status status, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM ProblemReport r WHERE r.id = :id")
    Optional<ProblemReport> findByIdForUpdate(@Param("id") Long id);
}
