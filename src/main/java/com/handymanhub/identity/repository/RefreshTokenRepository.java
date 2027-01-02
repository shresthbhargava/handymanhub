package com.handymanhub.identity.repository;


import com.handymanhub.identity.model.RefreshToken;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDateTime;
import java.util.Optional;

// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
// Only 4 queries we need. Let's understand WHY each exists:
//
// 1. findByTokenHash — the core lookup. User sends raw token,
//    we hash it, then look it up here. This is called on every /refresh.
//
// 2. deleteByTokenHash — token rotation. After successfully using
//    a refresh token, we DELETE the old one and create a new one.
//    This ensures each refresh token is single-use.
//
// 3. revokeAllByUserId — "logout from all devices". If a user
//    reports their account compromised, we revoke every token.
//    @Modifying + @Query because Spring Data can't derive
//    "update ... set revoked = true where user_id = ?" automatically.
//
// 4. deleteAllByExpiresAtBefore — cleanup job. Run this periodically
//    to remove expired tokens and keep the table small.
//    Without cleanup, the table grows forever.
// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

    // Called on every /refresh request
    Optional<RefreshToken> findByTokenHash(String tokenHash);

    // Whose token it is, without loading the token or the user: rotation must
    // lock the user before it reads either.
    @Query("SELECT rt.user.id FROM RefreshToken rt WHERE rt.tokenHash = :tokenHash")
    Optional<Long> findUserIdByTokenHash(@Param("tokenHash") String tokenHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT rt FROM RefreshToken rt WHERE rt.tokenHash = :tokenHash")
    Optional<RefreshToken> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

    // Called after successful refresh (token rotation)
    void deleteByTokenHash(String tokenHash);

    // Called on "logout all devices" (future feature)
    @Modifying
    @Query("UPDATE RefreshToken rt SET rt.revoked = true WHERE rt.user.id = :userId")
    void revokeAllByUserId(Long userId);

    // Every session but the one still in use, e.g. after a password change.
    @Modifying
    @Query("UPDATE RefreshToken rt SET rt.revoked = true WHERE rt.user.id = :userId AND rt.tokenHash <> :keptHash")
    int revokeAllByUserIdExcept(@Param("userId") Long userId, @Param("keptHash") String keptHash);

    // Called by a scheduled cleanup job (keeps table small)
    void deleteAllByExpiresAtBefore(LocalDateTime now);
}