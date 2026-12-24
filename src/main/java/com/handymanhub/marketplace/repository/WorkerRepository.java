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

import java.util.List;

public interface WorkerRepository extends JpaRepository<Worker, Long> {

    // SELECT ... FOR UPDATE on the worker row. Concurrent booking attempts for
    // the same worker queue up here; different workers don't block each other.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT w FROM Worker w WHERE w.id = :id")
    Optional<Worker> findByIdForUpdate(@Param("id") Long id);


    boolean existsByPhone(String phone);

    boolean existsByPhoneAndIdNot(String phone, Long id);

    // The lists below are public: a withdrawn listing is in none of them.

    // Old List methods (kept for old service methods)


    // Paginated versions (different param count = valid overloading)
    @Query("SELECT w FROM Worker w WHERE " +
           "w.withdrawnAt IS NULL AND " +
           "(:available IS NULL OR w.available = :available) AND " +
           "(:pincode IS NULL OR w.pincode = :pincode)")
    Page<Worker> findAllFiltered(@Param("available") Boolean available,
                                 @Param("pincode") String pincode,
                                 Pageable pageable);

    Page<Worker> findByPincodeAndAvailableTrueAndWithdrawnAtIsNull(String pincode, Pageable pageable);

    Page<Worker> findByContractorIdAndWithdrawnAtIsNull(Long contractorId, Pageable pageable);

}