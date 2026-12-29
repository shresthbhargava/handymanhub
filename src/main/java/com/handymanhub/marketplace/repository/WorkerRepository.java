package com.handymanhub.marketplace.repository;

import com.handymanhub.marketplace.model.Worker;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import java.util.Optional;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Set;

public interface WorkerRepository extends JpaRepository<Worker, Long> {

    // SELECT ... FOR UPDATE on the worker row. Concurrent booking attempts for
    // the same worker queue up here; different workers don't block each other.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT w FROM Worker w WHERE w.id = :id")
    Optional<Worker> findByIdForUpdate(@Param("id") Long id);


    boolean existsByPhone(String phone);

    boolean existsByPhoneAndIdNot(String phone, Long id);

    // The lists below are public: a withdrawn listing is in none of them, and
    // neither is any listing in `linked` (pilot participants', for a non-admin;
    // see ListingVisibility). JPQL, never native SQL: Spring Data passes sort
    // properties into native SQL as written, so ?sort=dailyRate would break.

    @Query("SELECT w FROM Worker w WHERE " +
           "w.withdrawnAt IS NULL AND " +
           "(:available IS NULL OR w.available = :available) AND " +
           "(:pincode IS NULL OR w.pincode = :pincode) AND " +
           "(:noLinked = true OR w.id NOT IN :linked)")
    Page<Worker> findAllFiltered(@Param("available") Boolean available,
                                 @Param("pincode") String pincode,
                                 @Param("noLinked") boolean noLinked,
                                 @Param("linked") Collection<Long> linked,
                                 Pageable pageable);

    default Page<Worker> findAllFiltered(Boolean available, String pincode, Set<Long> linked, Pageable pageable) {
        return findAllFiltered(available, pincode, LinkedListings.none(linked), LinkedListings.inClause(linked),
                pageable);
    }

    @Query("SELECT w FROM Worker w WHERE " +
           "w.withdrawnAt IS NULL AND w.available = true AND w.pincode = :pincode AND " +
           "(:noLinked = true OR w.id NOT IN :linked)")
    Page<Worker> findAvailableByPincode(@Param("pincode") String pincode,
                                        @Param("noLinked") boolean noLinked,
                                        @Param("linked") Collection<Long> linked,
                                        Pageable pageable);

    default Page<Worker> findAvailableByPincode(String pincode, Set<Long> linked, Pageable pageable) {
        return findAvailableByPincode(pincode, LinkedListings.none(linked), LinkedListings.inClause(linked), pageable);
    }

    @Query("SELECT w FROM Worker w WHERE " +
           "w.withdrawnAt IS NULL AND w.contractor.id = :contractorId AND " +
           "(:noLinked = true OR w.id NOT IN :linked)")
    Page<Worker> findByContractor(@Param("contractorId") Long contractorId,
                                  @Param("noLinked") boolean noLinked,
                                  @Param("linked") Collection<Long> linked,
                                  Pageable pageable);

    default Page<Worker> findByContractor(Long contractorId, Set<Long> linked, Pageable pageable) {
        return findByContractor(contractorId, LinkedListings.none(linked), LinkedListings.inClause(linked), pageable);
    }

}