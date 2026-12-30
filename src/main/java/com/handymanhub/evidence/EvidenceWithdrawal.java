package com.handymanhub.evidence;

import com.handymanhub.evidence.media.MediaStore;
import com.handymanhub.evidence.model.Evidence;
import com.handymanhub.evidence.model.EvidenceMedia;
import com.handymanhub.evidence.model.EvidenceStatus;
import com.handymanhub.evidence.repository.EvidenceMediaRepository;
import com.handymanhub.evidence.repository.EvidenceRepository;
import com.handymanhub.shared.ServiceUnavailableException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Takes evidence out of use: all of a worker's when they withdraw their consent,
 * or one draft that a new item replaces.
 */
@Service
public class EvidenceWithdrawal {

    private final EvidenceRepository evidence;
    private final EvidenceMediaRepository media;
    private final MediaStore mediaStore;

    public EvidenceWithdrawal(EvidenceRepository evidence, EvidenceMediaRepository media, MediaStore mediaStore) {
        this.evidence = evidence;
        this.media = media;
        this.mediaStore = mediaStore;
    }

    /**
     * Withdraws every item of the worker, drafts too, and deletes their photos.
     * Returns the ids of those this call withdrew; the files of items withdrawn
     * before are deleted again, in case an old upload URL was used since.
     *
     * <p>The files are deleted as the last step before the caller's transaction
     * commits. A failure then rolls all of it back with
     * {@link ServiceUnavailableException}; files already deleted stay deleted,
     * and repeating the withdrawal finishes the job.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<UUID> withdrawAllOf(Long workerProfileId) {
        List<UUID> withdrawn = new ArrayList<>();
        List<String> keys = new ArrayList<>();
        for (Evidence item : evidence.findByWorkerProfileIdForUpdate(workerProfileId)) {
            if (item.getStatus() != EvidenceStatus.WITHDRAWN) {
                item.withdraw();
                withdrawn.add(item.getId());
            }
            keys.addAll(erasePhotos(item));
        }
        deleteBeforeCommit(keys, "Could not delete media; retry the withdrawal");
        return withdrawn;
    }

    /**
     * Withdraws one item and deletes its photos as above, if it is still a draft
     * of this worker's; false, changing nothing, if not. The change is written at
     * once, so that the caller can give the item's booking to another.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean supersedeDraft(UUID id, Long workerProfileId) {
        // Locked: a submit under way finishes first, and is then seen.
        Evidence item = evidence.findByIdForUpdate(id).orElse(null);
        if (item == null || item.getStatus() != EvidenceStatus.DRAFT
                || !item.getWorkerProfileId().equals(workerProfileId)) {
            return false;
        }
        item.withdraw();
        deleteBeforeCommit(erasePhotos(item), "Could not delete media; try again");
        // Hibernate would otherwise insert the new holder before this update.
        evidence.flush();
        return true;
    }

    /** Marks the item's photos erased; returns the keys their files may be under. */
    private List<String> erasePhotos(Evidence item) {
        List<String> keys = new ArrayList<>();
        for (EvidenceMedia photo : media.findByEvidenceIdOrderByCreatedAtAscIdAsc(item.getId())) {
            // Built from the ids, not read from the row: the upload and the
            // verified copy both, whichever of them the row last named.
            String upload = "evidence/" + item.getId() + "/" + photo.getId();
            keys.add(upload);
            keys.add(upload + "/verified");
            photo.erased();
        }
        return keys;
    }

    // Deleting cannot be undone, so it waits until every database change of the
    // whole transaction has been written and accepted.
    private void deleteBeforeCommit(List<String> keys, String failure) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void beforeCommit(boolean readOnly) {
                evidence.flush();
                try {
                    keys.forEach(mediaStore::delete);
                } catch (RuntimeException e) {
                    throw new ServiceUnavailableException(failure, e);
                }
            }
        });
    }
}
