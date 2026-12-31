package com.handymanhub.evidence.service;

import com.handymanhub.audit.AuditActor;
import com.handymanhub.audit.AuditService;
import com.handymanhub.catalogue.TaskInfo;
import com.handymanhub.catalogue.TradeCatalogue;
import com.handymanhub.evidence.EvidenceSubmitted;
import com.handymanhub.evidence.EvidenceWithdrawal;
import com.handymanhub.evidence.dto.EvidenceDto;
import com.handymanhub.evidence.dto.EvidenceRequestDto;
import com.handymanhub.evidence.dto.MediaUploadDto;
import com.handymanhub.evidence.dto.MediaUploadRequestDto;
import com.handymanhub.evidence.media.MediaInspector;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.Dimension;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class EvidenceService {

    private static final Logger log = LoggerFactory.getLogger(EvidenceService.class);

    private record CleanedPhoto(EvidenceMedia photo, byte[] bytes, String sha256, Integer width, Integer height) {}

    /** created is false when the request repeated one that had already succeeded. */
    public record PutResult(EvidenceDto evidence, boolean created) {}

    private static final int MAX_PHOTOS = 4;
    private static final long MAX_PHOTO_BYTES = 2_097_152;
    private static final Set<String> PHOTO_TYPES = Set.of("image/jpeg", "image/webp");
    private static final Duration UPLOAD_URL_TTL = Duration.ofMinutes(5);
    private static final Instant EARLIEST_DEVICE_TIME = Instant.EPOCH;
    private static final Instant LATEST_DEVICE_TIME = Instant.parse("9999-12-31T23:59:59.999999Z");

    private final EvidenceRepository evidence;
    private final EvidenceMediaRepository media;
    private final MediaStore mediaStore;
    private final ProfileDirectory profiles;
    private final TradeCatalogue catalogue;
    private final BookingEvidence bookingEvidence;
    private final EvidenceWithdrawal withdrawal;
    private final ConsentRegistry consents;
    private final AuditService auditService;
    private final Clock clock;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate lockingTransaction;

    public EvidenceService(EvidenceRepository evidence,
                           EvidenceMediaRepository media,
                           MediaStore mediaStore,
                           ProfileDirectory profiles,
                           TradeCatalogue catalogue,
                           BookingEvidence bookingEvidence,
                           EvidenceWithdrawal withdrawal,
                           ConsentRegistry consents,
                           AuditService auditService,
                           Clock clock,
                           ApplicationEventPublisher events,
                           PlatformTransactionManager transactionManager) {
        this.evidence = evidence;
        this.media = media;
        this.mediaStore = mediaStore;
        this.profiles = profiles;
        this.catalogue = catalogue;
        this.bookingEvidence = bookingEvidence;
        this.withdrawal = withdrawal;
        this.consents = consents;
        this.auditService = auditService;
        this.clock = clock;
        this.events = events;
        // READ_COMMITTED: after waiting for a row lock, later reads must see what
        // the previous holder just committed.
        this.lockingTransaction = new TransactionTemplate(transactionManager);
        this.lockingTransaction.setIsolationLevel(Isolation.READ_COMMITTED.value());
    }

    /**
     * Creates a draft under the caller's id, or returns the one an identical
     * earlier request created.
     */
    // Deliberately not @Transactional: when two requests race, the loser's insert
    // fails and only a new transaction can read the winner's row.
    public PutResult put(UUID id, User actor, EvidenceRequestDto request) {
        Long bookingId = request.bookingId();
        if (bookingId != null) {
            bookingEvidence.requireEnabled();
        }
        boolean customerAgreed = bookingId != null && Boolean.TRUE.equals(request.customerAgreedToPhotos());
        CaptureMode mode = captureMode(actor);
        Long workerProfileId = mode == CaptureMode.SELF
                ? ownWorkerProfileId(actor, request.workerProfileId())
                : requireWorkerProfileId(request.workerProfileId());
        // Truncated to what the column keeps, so that a retry compares equal.
        Instant deviceCapturedAt = micros(storableDeviceTime(request.deviceCapturedAt()));
        Instant receivedAt = micros(clock.instant());
        Evidence draft = new Evidence(id, workerProfileId, request.taskId(), mode, actor.getId(),
                deviceCapturedAt, receivedAt, request.note());
        if (bookingId != null) {
            draft.attachTo(bookingId, customerAgreed ? receivedAt : null);
        }

        Optional<Evidence> existing = evidence.findById(id);
        if (existing.isPresent()) {
            return repeatOf(existing.get(), draft);
        }
        try {
            Evidence saved = lockingTransaction.execute(status -> create(draft, actor));
            return new PutResult(EvidenceDto.from(saved), true);
        } catch (DataIntegrityViolationException | ConflictException e) {
            // Most likely the same id, inserted since we looked: its insert
            // fails, or its booking now has evidence. If there is no such row,
            // it was something else.
            Optional<Evidence> winner = evidence.findById(id);
            if (winner.isPresent()) {
                return repeatOf(winner.get(), draft);
            }
            // The booking's unique index. Never a 500: the phone would retry it for ever.
            if (e instanceof DataIntegrityViolationException && bookingId != null) {
                throw new ConflictException(BookingEvidence.ALREADY_HAS_EVIDENCE);
            }
            throw e;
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
            photo = lockingTransaction.execute(status -> reservePhoto(evidenceId, actor, request));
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

    /**
     * Verifies, cleans and hashes the draft's photos and hands the item over for
     * assessment, all or nothing. Submitting a submitted item again changes and
     * publishes nothing.
     */
    public EvidenceDto submit(UUID id, User actor) {
        return lockingTransaction.execute(status -> submitLocked(id, actor));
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
        // A withdrawal in progress holds this lock: wait for it, then see it.
        consents.lockWorker(worker.userId());
        if (!consents.hasActiveConsent(worker.userId())) {
            throw new AccessDeniedException("Worker has no active consent");
        }
        Long bookingId = draft.getBookingId();
        if (bookingId != null) {
            bookingEvidence.requireConsentCovers(worker.userId());
            // A mentor can't say what a customer agreed to on the worker's job.
            if (draft.getCaptureMode() != CaptureMode.SELF) {
                throw new IllegalArgumentException("Only the worker can add photos of a booking");
            }
            replaceDraftOfBooking(draft, actor);
            bookingEvidence.check(actor, bookingId, task.tradeId(), draft.getCustomerPhotoPermissionAt() != null);
        }

        Evidence saved = evidence.saveAndFlush(draft);
        Map<String, Object> details = new HashMap<>(
                Map.of("taskId", saved.getTaskId(), "captureMode", saved.getCaptureMode().name()));
        // Never which booking: the audit log outlives a withdrawal, and the
        // booking row would lead from the pseudonym back to the person.
        if (bookingId != null) {
            details.put("fromBooking", true);
        }
        auditService.record(new AuditActor(actor.getId(), actor.getRole().name()),
                "EVIDENCE_CREATED", "evidence", saved.getId().toString(), details);
        return saved;
    }

    // A draft that was never submitted (the phone lost a photo, say) must not
    // hold the job for ever: the new item takes its place. Before the checks, so
    // that they see the booking free; if one refuses, all of this rolls back.
    // The same id is not another item but this request, repeated: left to put().
    private void replaceDraftOfBooking(Evidence draft, User actor) {
        evidence.findIdHoldingBooking(draft.getBookingId())
                .filter(holder -> !holder.equals(draft.getId()))
                .filter(holder -> withdrawal.supersedeDraft(holder, draft.getWorkerProfileId()))
                .ifPresent(holder -> auditService.record(
                        new AuditActor(actor.getId(), actor.getRole().name()),
                        "EVIDENCE_SUPERSEDED", "evidence", holder.toString(), Map.of("fromBooking", true)));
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

    private EvidenceDto submitLocked(UUID id, User actor) {
        // Locked until commit: a second submit waits and then finds the item
        // submitted, and no photo can be added meanwhile.
        Evidence item = evidence.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Evidence not found: " + id));
        if (!item.getCapturedByUserId().equals(actor.getId())) {
            throw new AccessDeniedException("Only the capturer can submit");
        }
        if (item.getStatus() == EvidenceStatus.SUBMITTED) {
            return EvidenceDto.from(item);
        }
        if (item.getStatus() == EvidenceStatus.WITHDRAWN) {
            throw new ConflictException("Withdrawn evidence cannot be submitted");
        }
        List<EvidenceMedia> photos = media.findByEvidenceIdOrderByCreatedAtAscIdAsc(id);
        if (photos.isEmpty()) {
            throw new ConflictException("Add at least one photo");
        }

        AuditActor auditActor = new AuditActor(actor.getId(), actor.getRole().name());
        verifyPhotos(item, photos, auditActor);
        Instant submittedAt = micros(clock.instant());
        item.submit(submittedAt);

        WorkerRef worker = profiles.workerByProfileId(item.getWorkerProfileId())
                .orElseThrow(() -> new IllegalStateException(
                        "No worker profile " + item.getWorkerProfileId()));
        TaskInfo task = catalogue.findTask(item.getTaskId())
                .orElseThrow(() -> new IllegalStateException("No task " + item.getTaskId()));
        events.publishEvent(new EvidenceSubmitted(id, worker.workerProfileId(), worker.userId(),
                task.taskId(), task.tradeId(), item.getCapturedByUserId(),
                worker.supervisingMentorProfileId(), submittedAt));
        auditService.record(auditActor, "EVIDENCE_SUBMITTED", "evidence", id.toString(),
                Map.of("photoCount", photos.size()));
        return EvidenceDto.from(item);
    }

    // Every photo is checked before any is written, so that a rejected submit
    // leaves storage as it was.
    private void verifyPhotos(Evidence item, List<EvidenceMedia> photos, AuditActor actor) {
        List<CleanedPhoto> cleaned = new ArrayList<>();
        Set<String> hashes = new HashSet<>();
        for (EvidenceMedia photo : photos) {
            CleanedPhoto result = clean(photo);
            if (!hashes.add(result.sha256())) {
                throw new ConflictException("The same photo was added twice");
            }
            cleaned.add(result);
        }

        List<String> uploads = new ArrayList<>();
        for (CleanedPhoto result : cleaned) {
            EvidenceMedia photo = result.photo();
            if (media.existsForAnotherWorker(result.sha256(), EvidenceMedia.Status.VERIFIED,
                    item.getWorkerProfileId())) {
                item.flagDuplicateMedia();
                auditService.record(actor, "MEDIA_RECYCLED", "evidence", item.getId().toString(),
                        Map.of("mediaId", photo.getId()));
            }
            // A key that no upload URL names: the URL for the upload stays valid
            // for minutes and could otherwise replace what was just verified.
            String key = photo.getObjectKey() + "/verified";
            mediaStore.put(key, result.bytes(), photo.getMime());
            uploads.add(photo.getObjectKey());
            photo.verified(key, result.sha256(), result.width(), result.height());
        }
        deleteAfterCommit(uploads);
    }

    private CleanedPhoto clean(EvidenceMedia photo) {
        byte[] uploaded;
        try {
            uploaded = mediaStore.fetch(photo.getObjectKey());
        } catch (ResourceNotFoundException e) {
            throw new ConflictException("Photo " + photo.getId() + " was not uploaded");
        }
        if (uploaded.length > MAX_PHOTO_BYTES) {
            throw new IllegalArgumentException(
                    "Photo " + photo.getId() + " is larger than " + MAX_PHOTO_BYTES + " bytes");
        }
        if (!MediaInspector.sniff(uploaded).equals(Optional.of(photo.getMime()))) {
            throw new IllegalArgumentException("Photo " + photo.getId() + " is not " + photo.getMime());
        }
        try {
            byte[] bytes = MediaInspector.stripMetadata(uploaded, photo.getMime());
            // ImageIO cannot read WebP; the size is only for display.
            Dimension size = photo.getMime().equals("image/jpeg") ? dimensions(bytes) : null;
            return new CleanedPhoto(photo, bytes, sha256(bytes),
                    size == null ? null : size.width, size == null ? null : size.height);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Photo " + photo.getId() + " is not a valid " + photo.getMime());
        }
    }

    // Reads the header only: a small file can declare a huge picture.
    private static Dimension dimensions(byte[] jpeg) {
        Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("jpeg");
        ImageReader reader = readers.next();
        try (ImageInputStream in = new MemoryCacheImageInputStream(new ByteArrayInputStream(jpeg))) {
            reader.setInput(in);
            return new Dimension(reader.getWidth(0), reader.getHeight(0));
        } catch (IOException e) {
            throw new IllegalArgumentException("Unreadable JPEG", e);
        } finally {
            reader.dispose();
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // Only once the rows point at the cleaned copies: after a rollback the
    // uploads are still needed for the retry.
    private void deleteAfterCommit(List<String> keys) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                for (String key : keys) {
                    try {
                        mediaStore.delete(key);
                    } catch (RuntimeException e) {
                        // The submission stands; the object is merely orphaned.
                        log.warn("Could not delete uploaded object {}", key, e);
                    }
                }
            }
        });
    }

    private static ConflictException mediaConflict(UUID mediaId) {
        return new ConflictException("Media " + mediaId + " already exists with different content");
    }

    private PutResult repeatOf(Evidence existing, Evidence request) {
        // Before comparing: withdrawal clears fields, so a true retry would no longer match.
        if (existing.getStatus() == EvidenceStatus.WITHDRAWN) {
            throw new ConflictException("Evidence was withdrawn");
        }
        boolean identical = existing.getCapturedByUserId().equals(request.getCapturedByUserId())
                && existing.getWorkerProfileId().equals(request.getWorkerProfileId())
                && existing.getTaskId().equals(request.getTaskId())
                && Objects.equals(existing.getDeviceCapturedAt(), request.getDeviceCapturedAt())
                && Objects.equals(existing.getNote(), request.getNote())
                && Objects.equals(existing.getBookingId(), request.getBookingId())
                // Given or not: the two times differ by definition.
                && (existing.getCustomerPhotoPermissionAt() == null)
                        == (request.getCustomerPhotoPermissionAt() == null);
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

    // A phone with a wrong clock must not lose its evidence over a time that is
    // only shown, never relied on. Null is also what every retry gets.
    private static Instant storableDeviceTime(Instant instant) {
        boolean storable = instant != null
                && !instant.isBefore(EARLIEST_DEVICE_TIME) && !instant.isAfter(LATEST_DEVICE_TIME);
        return storable ? instant : null;
    }

    private static Instant micros(Instant instant) {
        return instant == null ? null : instant.truncatedTo(ChronoUnit.MICROS);
    }
}
