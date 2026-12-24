package com.handymanhub.identity.repository;

import com.handymanhub.identity.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByEmail(String email);
    boolean existsByEmail(String email);
    Optional<User> findByPhone(String phone);

    /** Reads the row and holds a write lock on it until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") Long id);

    // The PIN-login counter is only changed by these single statements. Reading it
    // and writing it back from Java would lose concurrent failures.

    @Modifying
    @Query("UPDATE User u SET u.failedLogins = u.failedLogins + 1 WHERE u.id = :id")
    void incrementFailedLogins(@Param("id") Long id);

    /** Returns 1 if this call locked the account, 0 if it has not reached the threshold. */
    @Modifying
    @Query("UPDATE User u SET u.lockedUntil = :until, u.failedLogins = 0 "
            + "WHERE u.id = :id AND u.failedLogins >= :threshold")
    int lockIfFailedLoginsReach(@Param("id") Long id, @Param("threshold") int threshold,
                                @Param("until") Instant until);

    /**
     * Returns 0, changing nothing, if the account is locked at {@code now} or
     * has withdrawn. Being an update it sees the latest committed row, and waits
     * for a withdrawal that holds it.
     */
    @Modifying
    @Query("UPDATE User u SET u.failedLogins = 0 "
            + "WHERE u.id = :id AND u.withdrawnAt IS NULL "
            + "AND (u.lockedUntil IS NULL OR u.lockedUntil <= :now)")
    int resetFailedLoginsUnlessLocked(@Param("id") Long id, @Param("now") Instant now);

    @Modifying
    @Query("UPDATE User u SET u.pinHash = :pinHash, u.failedLogins = 0, u.lockedUntil = NULL "
            + "WHERE u.id = :id")
    void resetPin(@Param("id") Long id, @Param("pinHash") String pinHash);
}