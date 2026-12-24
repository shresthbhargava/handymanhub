package com.handymanhub.evidence.service;

import com.handymanhub.audit.AuditActor;
import com.handymanhub.audit.AuditService;
import com.handymanhub.catalogue.TaskInfo;
import com.handymanhub.catalogue.TradeCatalogue;
import com.handymanhub.evidence.dto.EvidenceDto;
import com.handymanhub.evidence.dto.EvidenceRequestDto;
import com.handymanhub.evidence.model.CaptureMode;
import com.handymanhub.evidence.model.Evidence;
import com.handymanhub.evidence.repository.EvidenceRepository;
import com.handymanhub.identity.ConsentRegistry;
import com.handymanhub.identity.MentorRef;
import com.handymanhub.identity.ProfileDirectory;
import com.handymanhub.identity.User;
import com.handymanhub.identity.WorkerRef;
import com.handymanhub.shared.ConflictException;
import com.handymanhub.shared.ResourceNotFoundException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
public class EvidenceService {

    /** created is false when the request repeated one that had already succeeded. */
    public record PutResult(EvidenceDto evidence, boolean created) {}

    private final EvidenceRepository evidence;
    private final ProfileDirectory profiles;
    private final TradeCatalogue catalogue;
    private final ConsentRegistry consents;
    private final AuditService auditService;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public EvidenceService(EvidenceRepository evidence,
                           ProfileDirectory profiles,
                           TradeCatalogue catalogue,
                           ConsentRegistry consents,
                           AuditService auditService,
                           Clock clock,
                           PlatformTransactionManager transactionManager) {
        this.evidence = evidence;
        this.profiles = profiles;
        this.catalogue = catalogue;
        this.consents = consents;
        this.auditService = auditService;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /**
     * Creates a draft under the caller's id, or returns the one an identical
     * earlier request created.
     */
    // Deliberately not @Transactional: when two requests race, the loser's insert
    // fails and only a new transaction can read the winner's row.
    public PutResult put(UUID id, User actor, EvidenceRequestDto request) {
        CaptureMode mode = captureMode(actor);
        Long workerProfileId = mode == CaptureMode.SELF
                ? ownWorkerProfileId(actor, request.workerProfileId())
                : requireWorkerProfileId(request.workerProfileId());
        // Truncated to what the column keeps, so that a retry compares equal.
        Instant deviceCapturedAt = micros(request.deviceCapturedAt());
        Evidence draft = new Evidence(id, workerProfileId, request.taskId(), mode, actor.getId(),
                deviceCapturedAt, micros(clock.instant()), request.note());

        Optional<Evidence> existing = evidence.findById(id);
        if (existing.isPresent()) {
            return repeatOf(existing.get(), draft);
        }
        try {
            Evidence saved = transaction.execute(status -> create(draft, actor));
            return new PutResult(EvidenceDto.from(saved), true);
        } catch (DataIntegrityViolationException e) {
            // Most likely the same id, inserted since we looked. If there is no
            // such row, it was some other constraint.
            Evidence winner = evidence.findById(id).orElseThrow(() -> e);
            return repeatOf(winner, draft);
        }
    }

    public EvidenceDto get(UUID id, User actor) {
        Evidence found = evidence.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Evidence not found: " + id));
        if (!canRead(found, actor)) {
            throw new AccessDeniedException("You cannot view this evidence");
        }
        return EvidenceDto.from(found);
    }

    private Evidence create(Evidence draft, User actor) {
        TaskInfo task = catalogue.findTask(draft.getTaskId())
                .orElseThrow(() -> new IllegalArgumentException("Unknown task: " + draft.getTaskId()));
        WorkerRef worker = profiles.workerByProfileId(draft.getWorkerProfileId())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Unknown worker profile: " + draft.getWorkerProfileId()));
        if (draft.getCaptureMode() == CaptureMode.ASSISTED) {
            requireMentorOfTrade(actor, task.tradeId());
        }
        if (!consents.hasActiveConsent(worker.userId())) {
            throw new AccessDeniedException("Worker has no active consent");
        }

        Evidence saved = evidence.saveAndFlush(draft);
        auditService.record(new AuditActor(actor.getId(), actor.getRole().name()),
                "EVIDENCE_CREATED", "evidence", saved.getId().toString(),
                Map.of("taskId", saved.getTaskId(), "captureMode", saved.getCaptureMode().name()));
        return saved;
    }

    private PutResult repeatOf(Evidence existing, Evidence request) {
        boolean identical = existing.getCapturedByUserId().equals(request.getCapturedByUserId())
                && existing.getWorkerProfileId().equals(request.getWorkerProfileId())
                && existing.getTaskId().equals(request.getTaskId())
                && Objects.equals(existing.getDeviceCapturedAt(), request.getDeviceCapturedAt())
                && Objects.equals(existing.getNote(), request.getNote());
        if (!identical) {
            throw new ConflictException("Evidence " + existing.getId() + " already exists with different content");
        }
        return new PutResult(EvidenceDto.from(existing), false);
    }

    private static CaptureMode captureMode(User actor) {
        return switch (actor.getRole()) {
            case WORKER -> CaptureMode.SELF;
            case MENTOR -> CaptureMode.ASSISTED;
            default -> throw new AccessDeniedException("Only workers and mentors can capture evidence");
        };
    }

    private Long ownWorkerProfileId(User actor, Long requested) {
        WorkerRef own = profiles.workerByUserId(actor.getId())
                .orElseThrow(() -> new AccessDeniedException("You have no worker profile"));
        if (requested != null && !requested.equals(own.workerProfileId())) {
            throw new AccessDeniedException("Workers can only capture their own evidence");
        }
        return own.workerProfileId();
    }

    private static Long requireWorkerProfileId(Long requested) {
        if (requested == null) {
            throw new IllegalArgumentException("workerProfileId is required");
        }
        return requested;
    }

    private void requireMentorOfTrade(User actor, Long tradeId) {
        MentorRef mentor = profiles.mentorByUserId(actor.getId())
                .orElseThrow(() -> new AccessDeniedException("You have no mentor profile"));
        if (!mentor.tradeId().equals(tradeId)) {
            throw new AccessDeniedException("The task is not in your trade");
        }
    }

    // Assigned mentors read through their assessment queue, not here.
    private boolean canRead(Evidence found, User actor) {
        return actor.getRole() == User.Role.ADMIN
                || found.getCapturedByUserId().equals(actor.getId())
                || profiles.workerByUserId(actor.getId())
                        .filter(worker -> worker.workerProfileId().equals(found.getWorkerProfileId()))
                        .isPresent();
    }

    private static Instant micros(Instant instant) {
        return instant == null ? null : instant.truncatedTo(ChronoUnit.MICROS);
    }
}
