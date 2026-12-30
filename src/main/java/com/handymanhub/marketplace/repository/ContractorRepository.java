package com.handymanhub.marketplace.repository;

import com.handymanhub.marketplace.model.Contractor;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ContractorRepository extends JpaRepository<Contractor, Long> {
    @Query("SELECT COUNT(w) FROM Worker w WHERE w.contractor.id = :contractorId")
    long countWorkersByContractorId(Long contractorId);

    // As WorkerRepository.findByIdForUpdate: a contractor is one crew, so booking
    // attempts for the same one queue up here.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Contractor c WHERE c.id = :id")
    Optional<Contractor> findByIdForUpdate(@Param("id") Long id);

    boolean existsByPhone(String phone);

    boolean existsByEmail(String email);

    Optional<Contractor> findByPhone(String phone);

    List<Contractor> findByVerifiedTrue();

    List<Contractor> findByPincode(String pincode);

    long countByVerifiedTrue();
}