package com.handymanhub.marketplace.repository;

import com.handymanhub.marketplace.model.Review;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
// QUERIES AND WHY THEY EXIST:
//
// 1. findByBookingId — check if a review already exists for a booking.
//    Used in service to enforce "one review per booking" rule.
//
// 2. findShownByWorkerId — "show this worker's reviews", newest first,
//    hidden ones left out. Used on the worker's profile page.
//
// 3. findByContractorId — same but for contractors.
//
// 4. totalsByWorkerId — the count and averages behind "4.3 ★ (12 reviews)"
//    on worker cards, and the four detailed averages on the profile, in
//    one SQL query. AVG skips NULLs, so older reviews without the detailed
//    parts count only in the overall average.
// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

@Repository
public interface ReviewRepository extends JpaRepository<Review, Long> {

    Optional<Review> findByBookingId(Long bookingId);

    /** The reviews shown for a worker: none hidden, newest first. */
    @Query("SELECT r FROM Review r WHERE r.worker.id = :workerId AND r.hiddenAt IS NULL "
            + "ORDER BY r.createdAt DESC, r.id DESC")
    Page<Review> findShownByWorkerId(@Param("workerId") Long workerId, Pageable pageable);

    Page<Review> findByContractorId(Long contractorId, Pageable pageable);

    /** Every review, hidden ones too, newest first: for admins. */
    @Query("SELECT r FROM Review r ORDER BY r.createdAt DESC, r.id DESC")
    Page<Review> findAllNewestFirst(Pageable pageable);

    @Query("SELECT r FROM Review r WHERE r.worker.id = :workerId ORDER BY r.createdAt DESC, r.id DESC")
    Page<Review> findAllByWorkerNewestFirst(@Param("workerId") Long workerId, Pageable pageable);

    /** A customer's own reviews, found by the email that links a login to its customer (Ownership). */
    @Query("SELECT r FROM Review r WHERE LOWER(r.customer.email) = LOWER(:email) ORDER BY r.createdAt DESC, r.id DESC")
    List<Review> findByCustomerEmail(@Param("email") String email);

    /** The counts behind a worker's rating. AVG skips NULLs; hidden reviews are left out. */
    record Totals(Long count, Double overall, Double punctuality, Double workQuality,
                  Double behaviour, Double cleanliness) {}

    @Query("SELECT new com.handymanhub.marketplace.repository.ReviewRepository$Totals("
            + "COUNT(r), AVG(r.rating), AVG(r.punctuality), AVG(r.workQuality), AVG(r.behaviour), AVG(r.cleanliness)) "
            + "FROM Review r WHERE r.worker.id = :workerId AND r.hiddenAt IS NULL")
    Totals totalsByWorkerId(@Param("workerId") Long workerId);

    @Query("SELECT COALESCE(AVG(r.rating), 0.0) FROM Review r WHERE r.contractor.id = :contractorId AND r.hiddenAt IS NULL")
    Double averageRatingByContractorId(@Param("contractorId") Long contractorId);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE Review r SET r.comment = NULL WHERE r.worker.id = :workerId")
    void eraseComments(@Param("workerId") Long workerId);
}
