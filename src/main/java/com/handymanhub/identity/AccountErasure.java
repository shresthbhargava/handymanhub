package com.handymanhub.identity;

import com.handymanhub.identity.repository.UserRepository;
import com.handymanhub.identity.service.RefreshTokenService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/** Erasure of a person's contact details from their account. */
@Service
public class AccountErasure {

    private final UserRepository users;
    private final RefreshTokenService refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public AccountErasure(UserRepository users, RefreshTokenService refreshTokens,
                          PasswordEncoder passwordEncoder, Clock clock) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    /**
     * Erases name, email, phone and PIN and signs the account out. Returns false
     * if the details had already been erased. The caller holds the row's lock
     * ({@link ConsentRegistry#lockWorker}).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean erase(Long userId) {
        User user = users.findById(userId)
                .orElseThrow(() -> new IllegalStateException("No user " + userId));
        refreshTokens.revokeAllFor(userId);
        if (user.getWithdrawnAt() != null) {
            return false;
        }
        // Nobody knows the password this is the hash of.
        user.eraseContactDetails(passwordEncoder.encode(UUID.randomUUID().toString()),
                clock.instant().truncatedTo(ChronoUnit.MICROS));
        return true;
    }
}
