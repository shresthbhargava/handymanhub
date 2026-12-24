package com.handymanhub.identity.service;

import com.handymanhub.audit.AuditActor;
import com.handymanhub.audit.AuditService;
import com.handymanhub.identity.User;
import com.handymanhub.identity.dto.response.AuthResponseDto;
import com.handymanhub.identity.repository.UserRepository;
import com.handymanhub.identity.security.JwtService;
import com.handymanhub.shared.InvalidCredentialsException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Phone + PIN login for staff. A 6-digit PIN is guessable, so five failures in a
 * row lock the account. Every rejection looks the same to the client, so it can't
 * tell an unknown number from a wrong PIN or a locked account.
 */
@Service
public class PinLoginService {

    private static final Logger log = LoggerFactory.getLogger(PinLoginService.class);

    private static final Set<User.Role> PIN_ROLES =
            Set.of(User.Role.WORKER, User.Role.MENTOR, User.Role.ASSESSOR);
    private static final int MAX_FAILURES = 5;
    private static final Duration LOCK_DURATION = Duration.ofMinutes(15);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtUtil;
    private final RefreshTokenService refreshTokenService;
    private final AuditService auditService;
    private final Clock clock;
    // Checked when there is no real PIN hash, so an unknown number takes as long
    // to reject as a known one. Encoded here so its cost matches real hashes.
    private final String dummyHash;

    public PinLoginService(UserRepository userRepository,
                           PasswordEncoder passwordEncoder,
                           JwtService jwtUtil,
                           RefreshTokenService refreshTokenService,
                           AuditService auditService,
                           Clock clock) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
        this.refreshTokenService = refreshTokenService;
        this.auditService = auditService;
        this.clock = clock;
        this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    // noRollbackFor: a rejection must still commit the failure count and the lock.
    @Transactional(noRollbackFor = InvalidCredentialsException.class)
    public AuthResponseDto login(String phone, String pin) {
        User user = userRepository.findByPhone(phone)
                .filter(u -> PIN_ROLES.contains(u.getRole()) && u.getPinHash() != null)
                .orElse(null);
        boolean pinMatches = passwordEncoder.matches(pin, user != null ? user.getPinHash() : dummyHash);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);

        if (user == null || isLocked(user, now)) {
            throw rejected();
        }
        if (!pinMatches) {
            recordFailure(user, now);
            throw rejected();
        }
        // Another request may have locked the account since it was read above.
        if (userRepository.resetFailedLoginsUnlessLocked(user.getId(), now) == 0) {
            throw rejected();
        }

        log.info("User logged in by PIN id={}", user.getId());

        return AuthResponseDto.builder()
                .token(jwtUtil.generateToken(user))
                .refreshToken(refreshTokenService.createToken(user))
                .userId(user.getId())
                .name(user.getName())
                .email(user.getEmail())
                .role(user.getRole().name())
                .build();
    }

    private static boolean isLocked(User user, Instant now) {
        return user.getLockedUntil() != null && user.getLockedUntil().isAfter(now);
    }

    private void recordFailure(User user, Instant now) {
        userRepository.incrementFailedLogins(user.getId());
        Instant until = now.plus(LOCK_DURATION);
        if (userRepository.lockIfFailedLoginsReach(user.getId(), MAX_FAILURES, until) == 1) {
            // A worker's raw id must not sit next to their pseudonym in the audit log.
            String entityId = user.getRole() == User.Role.WORKER
                    ? auditService.workerPseudonym(user.getId())
                    : String.valueOf(user.getId());
            auditService.record(new AuditActor(user.getId(), user.getRole().name()),
                    "LOGIN_LOCKED", "user", entityId,
                    Map.of("lockedUntil", until.toString()));
        }
    }

    private static InvalidCredentialsException rejected() {
        return new InvalidCredentialsException("Invalid phone or PIN");
    }
}
