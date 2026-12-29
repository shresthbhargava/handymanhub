package com.handymanhub.evidence;

import com.handymanhub.evidence.media.MediaStore;
import com.handymanhub.evidence.model.Evidence;
import com.handymanhub.evidence.model.EvidenceMedia;
import com.handymanhub.evidence.model.EvidenceStatus;
import com.handymanhub.evidence.repository.EvidenceMediaRepository;
import com.handymanhub.evidence.repository.EvidenceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/** Read access to evidence for other modules. Callers decide who may see it. */
@Service
@Transactional(readOnly = true)
public class EvidenceQueries {

    private final EvidenceRepository evidence;
    private final EvidenceMediaRepository media;
    private final MediaStore mediaStore;

    public EvidenceQueries(EvidenceRepository evidence, EvidenceMediaRepository media, MediaStore mediaStore) {
        this.evidence = evidence;
        this.media = media;
        this.mediaStore = mediaStore;
    }

    /** Ids of the evidence now SUBMITTED (not drafts, not withdrawn), oldest submission first. */
    public List<UUID> submittedEvidenceIds() {
        return evidence.findIdsByStatus(EvidenceStatus.SUBMITTED);
    }

    /** Each item now SUBMITTED (not drafts, not withdrawn), by id, with its worker's profile id. */
    public Map<UUID, Long> workerOfSubmitted() {
        return evidence.findWorkersByStatus(EvidenceStatus.SUBMITTED).stream()
                .collect(Collectors.toMap(EvidenceRepository.ItemWorker::getId,
                        EvidenceRepository.ItemWorker::getWorkerProfileId));
    }

    /**
     * How many items were submitted from {@code from} (inclusive) to {@code to}
     * (exclusive), including those withdrawn since.
     */
    public long submittedBetween(Instant from, Instant to) {
        return evidence.countBySubmittedAtGreaterThanEqualAndSubmittedAtLessThan(from, to);
    }

    /** How many drafts the server received before {@code olderThan} and that are still drafts. */
    public long staleDrafts(Instant olderThan) {
        return evidence.countByStatusAndServerReceivedAtBefore(EvidenceStatus.DRAFT, olderThan);
    }

    public Optional<EvidenceSummary> summary(UUID id) {
        return evidence.findById(id).map(EvidenceQueries::toSummary);
    }

    /**
     * The item, locked against change until the caller's transaction ends. Take
     * it before locking anything that a withdrawal locks after evidence.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<EvidenceSummary> lockedSummary(UUID id) {
        return evidence.findByIdForShare(id).map(EvidenceQueries::toSummary);
    }

    /** All of one worker's items, whatever their status, newest first. */
    public List<EvidenceSummary> listForWorker(Long workerProfileId) {
        return evidence.findByWorkerProfileIdOrderByServerReceivedAtDescIdAsc(workerProfileId).stream()
                .map(EvidenceQueries::toSummary)
                .toList();
    }

    /** What the worker has submitted and not withdrawn, oldest submission first. */
    public List<SubmittedEvidence> submittedEvidenceOf(Long workerProfileId) {
        return evidence.findByWorkerProfileIdAndStatusOrderBySubmittedAtAscIdAsc(workerProfileId,
                        EvidenceStatus.SUBMITTED).stream()
                .map(e -> new SubmittedEvidence(e.getId(), e.getTaskId(), e.getSubmittedAt()))
                .toList();
    }

    /** Download URLs, valid for ttl, of the item's verified photos; unverified uploads are never handed out. */
    public List<URI> photoUrls(UUID id, Duration ttl) {
        return media.findByEvidenceIdOrderByCreatedAtAscIdAsc(id).stream()
                .filter(photo -> photo.getStatus() == EvidenceMedia.Status.VERIFIED)
                .map(photo -> mediaStore.presignGet(photo.getObjectKey(), ttl))
                .toList();
    }

    private static EvidenceSummary toSummary(Evidence e) {
        return new EvidenceSummary(e.getId(), e.getWorkerProfileId(), e.getTaskId(), e.getCaptureMode().name(),
                e.getCapturedByUserId(), e.getDeviceCapturedAt(), e.getServerReceivedAt(), e.getSubmittedAt(),
                e.getNote(), e.getStatus().name());
    }
}
