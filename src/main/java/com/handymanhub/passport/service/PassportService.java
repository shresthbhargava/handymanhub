package com.handymanhub.passport.service;

import com.handymanhub.audit.AuditActor;
import com.handymanhub.audit.AuditService;
import com.handymanhub.identity.ConsentRegistry;
import com.handymanhub.identity.ProfileDirectory;
import com.handymanhub.identity.User;
import com.handymanhub.identity.UserDirectory;
import com.handymanhub.identity.WorkerRef;
import com.handymanhub.passport.config.PassportProperties;
import com.handymanhub.passport.dto.IssuedPassportDto;
import com.handymanhub.passport.dto.PassportKeysDto;
import com.handymanhub.passport.model.Passport;
import com.handymanhub.passport.model.Passport.EndReason;
import com.handymanhub.passport.repository.PassportRepository;
import com.handymanhub.passport.token.PassportKeys;
import com.handymanhub.passport.token.PassportPayload;
import com.handymanhub.passport.token.PassportSigner;
import com.handymanhub.passport.token.PassportTrade;
import com.handymanhub.scoring.Competency;
import com.handymanhub.shared.ConflictException;
import com.handymanhub.shared.ResourceNotFoundException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Issues, revokes and answers for skill passports (spec 5.5, counts only).
 * Never reads practical tests: a passport shows assessed evidence and nothing else.
 */
@Service
public class PassportService {

    public static final Duration VALIDITY = Duration.ofDays(90);
    /** The pilot's time zone: a passport carries only its issue day there. */
    public static final ZoneId ISSUE_ZONE = ZoneId.of("Asia/Kolkata");

    private static final Pattern PID = Pattern.compile("[A-Za-z0-9_-]{22}");
    // Passport audit rows name no passport and no worker (entity_id is NOT NULL).
    private static final String AUDIT_ENTITY = "passport";
    private static final String AUDIT_ENTITY_ID = "-";

    private final PassportKeys keys;
    private final PassportRepository passports;
    private final ProfileDirectory profiles;
    private final ConsentRegistry consents;
    private final PassportProperties properties;
    private final UserDirectory users;
    private final Competency competency;
    private final AuditService audit;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public PassportService(PassportKeys keys, PassportRepository passports, ProfileDirectory profiles,
                           ConsentRegistry consents, PassportProperties properties,
                           UserDirectory users, Competency competency,
                           AuditService audit, Clock clock) {
        this.keys = keys;
        this.passports = passports;
        this.profiles = profiles;
        this.consents = consents;
        this.properties = properties;
        this.users = users;
        this.competency = competency;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * A new passport for the calling worker; the ones before it stop being
     * current. Trades with no counted item, and safety-capped trades, are left
     * off (owner decision, 2026-12-30); with none left, 409.
     * 409 too unless the worker's consent version is one that covers passports.
     */
    // READ_COMMITTED so the consent check, made once the worker's lock is
    // granted, sees what a withdrawal that held it committed.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public IssuedPassportDto issue(User actor, PassportName.Form form) {
        PassportSigner signer = keys.signer();
        WorkerRef worker = ownProfile(actor);
        consents.lockWorker(worker.userId());
        if (!consents.hasActiveConsent(worker.userId())) {
            throw new AccessDeniedException("Worker has no active consent");
        }
        if (consents.activeVersion(worker.userId()).filter(properties.consentVersions()::contains).isEmpty()) {
            throw new ConflictException("consentDoesNotCoverPassports");
        }
        // Read under the lock: the name as the admin onboarded it.
        String name = PassportName.of(users.byIds(List.of(worker.userId())).get(worker.userId()).getName(), form);
        List<PassportTrade> trades = competency.evidenceCounts(worker.workerProfileId()).stream()
                .filter(count -> count.items() > 0 && !count.safetyCapped())
                .map(count -> new PassportTrade(count.tradeCode(), count.items(), count.mentors()))
                .toList();
        if (trades.isEmpty()) {
            throw new ConflictException("No trade has assessed work to show yet");
        }

        // The day only (issueDay); so expiry is up to a day short of 90 days.
        Instant issuedAt = issueDay(clock.instant());
        Instant expiresAt = issuedAt.plus(VALIDITY);
        int superseded = passports.endOpen(worker.workerProfileId(), issuedAt, EndReason.SUPERSEDED);
        String pid = newPid();
        passports.save(new Passport(pid, worker.workerProfileId(), signer.kid(), issuedAt, expiresAt));
        // This row's time is the token's iat, and the audit log is never
        // rewritten: so no worker, pseudonym or pid in it, only counts.
        audit.record(AuditActor.system(), "PASSPORT_ISSUED", AUDIT_ENTITY, AUDIT_ENTITY_ID,
                Map.of("trades", trades.size(), "nameForm", form.name(), "superseded", superseded));
        String token = signer.sign(new PassportPayload(PassportPayload.VERSION, pid, name, trades,
                issuedAt.getEpochSecond(), expiresAt.getEpochSecond()));
        return new IssuedPassportDto(token, pid, expiresAt);
    }

    /** Every current passport of the calling worker stops being current. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void revokeOwn(User actor) {
        WorkerRef worker = ownProfile(actor);
        consents.lockWorker(worker.userId());
        int revoked = passports.endOpen(worker.workerProfileId(),
                clock.instant().truncatedTo(ChronoUnit.MICROS), EndReason.REVOKED);
        if (revoked > 0) {
            // As PASSPORT_ISSUED: by the system, a count only.
            audit.record(AuditActor.system(), "PASSPORT_REVOKED", AUDIT_ENTITY, AUDIT_ENTITY_ID,
                    Map.of("revoked", revoked));
        }
    }

    /**
     * For a lost phone: every current passport of the worker stops being
     * current, as if they had revoked them. Recorded by the admin, who did
     * it, with a count only: never the worker, their pseudonym or a pid.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void revokeFor(User admin, Long workerProfileId) {
        WorkerRef worker = profiles.workerByProfileId(workerProfileId)
                .orElseThrow(() -> new ResourceNotFoundException("Worker profile", workerProfileId));
        consents.lockWorker(worker.userId());
        int revoked = passports.endOpen(worker.workerProfileId(),
                clock.instant().truncatedTo(ChronoUnit.MICROS), EndReason.REVOKED);
        if (revoked > 0) {
            audit.record(new AuditActor(admin.getId(), admin.getRole().name()), "PASSPORT_REVOKED",
                    AUDIT_ENTITY, AUDIT_ENTITY_ID, Map.of("revoked", revoked));
        }
    }

    /**
     * Whether the passport is current: issued, not ended, not expired. An
     * unknown or malformed pid is simply not current; why one ended is never
     * said. Neither logged nor audited.
     */
    @Transactional(readOnly = true)
    public boolean isCurrent(String pid) {
        if (pid == null || !PID.matcher(pid).matches()) {
            return false;
        }
        Instant now = clock.instant();
        return passports.findById(pid).map(passport -> passport.isCurrentAt(now)).orElse(false);
    }

    /** The current key, if the pair passed the startup probe, and the retired keys still trusted. */
    public PassportKeysDto keys() {
        return new PassportKeysDto(keys.published(clock.instant()).stream()
                .map(key -> new PassportKeysDto.Key(key.kid(), "OKP", "Ed25519", key.x(),
                        key.notAfter() == null ? null : key.notAfter().getEpochSecond()))
                .toList());
    }

    /** Whether the key pair passed the startup probe, so a current key is published. */
    public boolean hasCurrentKey() {
        return keys.current().isPresent();
    }

    /**
     * 00:00 Asia/Kolkata on the day of {@code now}: issued_at, the token's iat
     * and (with VALIDITY) its exp. An exact time could be matched to the audit
     * row written as it was issued, and from there to the worker's rows near
     * it. No jitter: the same day always gives the same instant.
     */
    public static Instant issueDay(Instant now) {
        return now.atZone(ISSUE_ZONE).toLocalDate().atStartOfDay(ISSUE_ZONE).toInstant();
    }

    private WorkerRef ownProfile(User actor) {
        return profiles.workerByUserId(actor.getId())
                .orElseThrow(() -> new AccessDeniedException("Only a pilot worker has a passport"));
    }

    private String newPid() {
        byte[] bytes = new byte[16];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
