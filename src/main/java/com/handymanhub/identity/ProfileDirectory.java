package com.handymanhub.identity;

import com.handymanhub.identity.model.MentorProfile;
import com.handymanhub.identity.model.WorkerProfile;
import com.handymanhub.identity.repository.MentorProfileRepository;
import com.handymanhub.identity.repository.WorkerProfileRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Read access to worker and mentor profiles for other modules. */
@Service
@Transactional(readOnly = true)
public class ProfileDirectory {

    private final WorkerProfileRepository workerProfiles;
    private final MentorProfileRepository mentorProfiles;

    public ProfileDirectory(WorkerProfileRepository workerProfiles, MentorProfileRepository mentorProfiles) {
        this.workerProfiles = workerProfiles;
        this.mentorProfiles = mentorProfiles;
    }

    public Optional<WorkerRef> workerByUserId(Long userId) {
        return workerProfiles.findByUserId(userId).map(ProfileDirectory::toRef);
    }

    public Optional<WorkerRef> workerByProfileId(Long workerProfileId) {
        return workerProfiles.findById(workerProfileId).map(ProfileDirectory::toRef);
    }

    /** By the id of the worker's marketplace listing. */
    public Optional<WorkerRef> workerByListingId(Long workerListingId) {
        return workerProfiles.findByWorkerId(workerListingId).map(ProfileDirectory::toRef);
    }

    /**
     * The marketplace listings that worker profiles link to: pilot participants'
     * listings, which are private. Withdrawn workers' listings are included.
     */
    public Set<Long> linkedListingIds() {
        return Set.copyOf(workerProfiles.findAllWorkerIds());
    }

    /**
     * The marketplace listings of onboarded workers whose district contains
     * this text, in any letter case. Only for matching a search: the district
     * itself is not handed out. Letters, marks, spaces, dots, apostrophes and
     * hyphens only; anything else is refused.
     */
    public Set<Long> listingIdsInDistrict(String text) {
        if (text == null || !text.matches("[\\p{L}\\p{M} .'-]+")) {
            throw new IllegalArgumentException("A district is letters and spaces");
        }
        return Set.copyOf(workerProfiles.findWorkerIdsByDistrictContaining(text.trim().toLowerCase(java.util.Locale.ROOT)));
    }

    /** Whether a worker profile links to this marketplace listing; see {@link #linkedListingIds()}. */
    public boolean isLinkedListing(Long workerListingId) {
        return workerProfiles.existsByWorkerId(workerListingId);
    }

    /** Every worker, with or without consent: callers that publish anything must check it. */
    public List<WorkerRef> allWorkerProfiles() {
        return workerProfiles.findAll().stream().map(ProfileDirectory::toRef).toList();
    }

    /** Workers who have not withdrawn, in no particular order. */
    public List<WorkerRef> activeWorkers() {
        return workerProfiles.findAllNotWithdrawn().stream().map(ProfileDirectory::toRef).toList();
    }

    /** Every mentor, in no particular order. */
    public List<MentorRef> mentors() {
        return mentorProfiles.findAll().stream().map(ProfileDirectory::toRef).toList();
    }

    public Optional<MentorRef> mentorByUserId(Long userId) {
        return mentorProfiles.findByUserId(userId).map(ProfileDirectory::toRef);
    }

    /**
     * The trade's mentors, lowest profile id first, write-locked until the
     * caller's transaction ends, so that concurrent assignments see each
     * other's load.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<MentorRef> lockMentorsOfTrade(Long tradeId) {
        return mentorProfiles.findByTradeIdForUpdate(tradeId).stream().map(ProfileDirectory::toRef).toList();
    }

    private static MentorRef toRef(MentorProfile p) {
        return new MentorRef(p.getId(), p.getUserId(), p.getTradeId());
    }

    private static WorkerRef toRef(WorkerProfile p) {
        return new WorkerRef(p.getId(), p.getUserId(), p.getWorkerId(), p.getSupervisingMentorId());
    }
}
