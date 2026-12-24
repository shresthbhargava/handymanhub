package com.handymanhub.identity.repository;

import com.handymanhub.identity.model.MentorProfile;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface MentorProfileRepository extends JpaRepository<MentorProfile, Long> {
    Optional<MentorProfile> findByUserId(Long userId);
    boolean existsByUserId(Long userId);

    /** Holds a write lock on a trade's mentors until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM MentorProfile m WHERE m.tradeId = :tradeId ORDER BY m.id")
    List<MentorProfile> findByTradeIdForUpdate(@Param("tradeId") Long tradeId);
}
