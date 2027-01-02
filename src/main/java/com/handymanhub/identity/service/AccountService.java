package com.handymanhub.identity.service;

import com.handymanhub.identity.CustomerLinker;
import com.handymanhub.identity.User;
import com.handymanhub.identity.dto.response.AccountDto;
import com.handymanhub.identity.repository.UserRepository;
import com.handymanhub.shared.PerUserRateLimit;
import com.handymanhub.shared.ResourceNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;

/**
 * A customer's own account: their name, and their password. Changing the
 * password needs the current one, is rate-limited per user, and ends every
 * other session. Neither password is ever logged.
 */
@Service
public class AccountService {

    private static final Logger log = LoggerFactory.getLogger(AccountService.class);

    public static final int NAME_MIN = 2;
    public static final int NAME_MAX = 100;
    public static final int PASSWORD_MIN = 8;
    // BCrypt reads only the first 72 bytes.
    public static final int PASSWORD_MAX = 72;

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenService refreshTokens;
    private final CustomerLinker customers;
    private final PerUserRateLimit passwordTries;

    public AccountService(UserRepository users, PasswordEncoder passwordEncoder, RefreshTokenService refreshTokens,
                          CustomerLinker customers, Clock clock,
                          @Value("${app.account.password-changes-per-window:5}") int maxTries,
                          @Value("${app.account.password-window-minutes:15}") int windowMinutes) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.refreshTokens = refreshTokens;
        this.customers = customers;
        this.passwordTries = new PerUserRateLimit(clock, maxTries, Duration.ofMinutes(windowMinutes),
                "password changes");
    }

    @Transactional(readOnly = true)
    public AccountDto get(User actor) {
        User user = load(actor);
        return new AccountDto(user.getName(), user.getEmail());
    }

    @Transactional
    public AccountDto rename(User actor, String name) {
        String trimmed = name == null ? "" : name.strip();
        if (trimmed.length() < NAME_MIN || trimmed.length() > NAME_MAX) {
            throw new IllegalArgumentException("Name must be " + NAME_MIN + " to " + NAME_MAX + " characters");
        }
        User user = load(actor);
        user.setName(trimmed);
        users.save(user);
        customers.renameCustomer(user);
        log.info("Account renamed userId={}", user.getId());
        return new AccountDto(user.getName(), user.getEmail());
    }

    @Transactional
    public void changePassword(User actor, String currentPassword, String newPassword, String keptRefreshToken) {
        // Every try counts, a wrong current password too: it must not be guessed here.
        passwordTries.allow(actor.getId());
        if (newPassword == null || newPassword.length() < PASSWORD_MIN || newPassword.length() > PASSWORD_MAX) {
            throw new IllegalArgumentException("New password must be " + PASSWORD_MIN + " to " + PASSWORD_MAX
                    + " characters");
        }
        User user = users.findByIdForUpdate(actor.getId())
                .orElseThrow(() -> new ResourceNotFoundException("User", actor.getId()));
        if (currentPassword == null || !passwordEncoder.matches(currentPassword, user.getPassword())) {
            log.warn("Password change refused: wrong current password userId={}", user.getId());
            // A 400, not a 401: a 401 would make the app renew its token and send it again.
            throw new IllegalArgumentException("Current password is wrong");
        }
        user.setPassword(passwordEncoder.encode(newPassword));
        users.save(user);
        refreshTokens.revokeAllExcept(user.getId(), keptRefreshToken);
        log.info("Password changed userId={}", user.getId());
    }

    private User load(User actor) {
        return users.findById(actor.getId())
                .orElseThrow(() -> new ResourceNotFoundException("User", actor.getId()));
    }
}
