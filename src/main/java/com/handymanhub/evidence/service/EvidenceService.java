package com.handymanhub.evidence.service;

import com.handymanhub.audit.AuditActor;
import com.handymanhub.audit.AuditService;
import com.handymanhub.catalogue.TaskInfo;
import com.handymanhub.catalogue.TradeCatalogue;
import com.handymanhub.evidence.dto.EvidenceDto;
import com.handymanhub.evidence.dto.EvidenceRequestDto;
import com.handymanhub.evidence.dto.MediaUploadDto;
import com.handymanhub.evidence.dto.MediaUploadRequestDto;
import com.handymanhub.evidence.media.MediaStore;
import com.handymanhub.evidence.model.CaptureMode;
import com.handymanhub.evidence.model.Evidence;
import com.handymanhub.evidence.model.EvidenceMedia;
import com.handymanhub.evidence.model.EvidenceStatus;
import com.handymanhub.evidence.repository.EvidenceMediaRepository;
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
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class EvidenceService {

    /** created is false when the request repeated one that had already succeeded. */
    public record PutResult(EvidenceDto evidence, boolean created) {}

    private static final int MAX_PHOTOS = 4;
    private static final long MAX_PHOTO_BYTES = 2_097_152;
    private static final Set<String> PHOTO_TYPES = Set.of("image/jpeg", "image/webp");
    private static final Duration UPLOAD_URL_TTL = Duration.ofMinutes(5);

    private final EvidenceRepository evidence;
    private final EvidenceMediaRepository media;
    private final MediaStore mediaStore;
    private final ProfileDirectory profiles;
    private final TradeCatalogue catalogue;
    private final ConsentRegistry consents;
    private final AuditService auditService;
    private final Clock clock;
    private final TransactionTemplate transaction;
    private final TransactionTemplate photoTransaction;

    public EvidenceService(EvidenceRepository evidence,
                           EvidenceMediaRepository media,
                           MediaStore mediaStore,
                           ProfileDirectory profiles,
                           TradeCatalogue catalogue,
                           ConsentRegistry consents,
                           AuditService auditService,
                           Clock clock,
                           PlatformTransactionManager transactionManager) {
        this.evidence = evidence;
        this.media = media;
        this.mediaStore = mediaStore;
        this.profiles = profiles;
        this.catalogue = catalogue;
        this.consents = consents;
        this.auditService = auditService;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
        // READ_COMMITTED: after waiting for the lock on the evidence row, the
        // count must see the photos the previous holder just committed.
        this.photoTransaction = new TransactionTemplate(transactionManager);
        this.photoTransaction.setIsolationLevel(Isolation.READ_COMMITTED.value());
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

    /**
     * A short-lived URL for uploading one photo of the caller's draft. Asking
     * again for the same mediaId gives a new URL for the same photo, so a retry
     * uses up no further slot.
     */
    public MediaUploadDto requestUpload(UUID evidenceId, User actor, MediaUploadRequestDto request) {
        EvidenceMedia photo;
        try {
            photo = photoTransaction.execute(status -> reservePhoto(evidenceId, actor, request));
        } catch (DataIntegrityViolationException e) {
            // The lock is per evidence row, so only another item can have taken
            // this mediaId since we looked. If none did, it was something else.
            if (!media.existsById(request.mediaId())) {
                throw e;
            }
            throw mediaConflict(request.mediaId());
        }
        return new MediaUploadDto(
                photo.getId(),
                mediaStore.presignPut(photo.getObjectKey(), photo.getMime(), photo.getBytes(), UPLOAD_URL_TTL),
                "PUT",
                Map.of("Content-Type", photo.getMime()),
                micros(clock.instant()).plus(UPLOAD_URL_TTL));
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

    private EvidenceMedia reservePhoto(UUID evidenceId, User actor, MediaUploadRequestDto request) {
        // Locked until commit, so that concurrent new photos are counted one at
        // a time and cannot pass the limit together.
        Evidence item = evidence.findByIdForUpdate(evidenceId)
                .orElseThrow(() -> new ResourceNotFoundException("Evidence not found: " + evidenceId));
        if (!item.getCapturedByUserId().equals(actor.getId())) {
            throw new AccessDeniedException("Only the capturer can upload photos");
        }
        if (item.getStatus() != EvidenceStatus.DRAFT) {
            throw new ConflictException("Photos can only be added to a draft");
        }

        Optional<EvidenceMedia> known = media.findById(request.mediaId());
        if (known.isPresent()) {
            EvidenceMedia photo = known.get();
            if (!photo.getEvidenceId().equals(evidenceId)
                    || !photo.getMime().equals(request.contentType())
                    || photo.getBytes().longValue() != request.bytes()) {
                throw mediaConflict(request.mediaId());
            }
            return photo;
        }

        if (!PHOTO_TYPES.contains(request.contentType())) {
            throw new IllegalArgumentException("contentType must be image/jpeg or image/webp");
        }
        if (request.bytes() < 1 || request.bytes() > MAX_PHOTO_BYTES) {
            throw new IllegalArgumentException("bytes must be between 1 and " + MAX_PHOTO_BYTES);
        }
        if (media.countByEvidenceId(evidenceId) >= MAX_PHOTOS) {
            throw new ConflictException("At most " + MAX_PHOTOS + " photos per evidence");
        }
        return media.saveAndFlush(new EvidenceMedia(request.mediaId(), evidenceId,
                "evidence/" + evidenceId + "/" + request.mediaId(),
                request.contentType(), Math.toIntExact(request.bytes()), micros(clock.instant())));
    }

    private static ConflictException mediaConflict(UUID mediaId) {
        return new ConflictException("Media " + mediaId + " already exists with different content");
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
