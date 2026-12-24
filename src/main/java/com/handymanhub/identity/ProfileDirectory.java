package com.handymanhub.identity;

import com.handymanhub.identity.model.WorkerProfile;
import com.handymanhub.identity.repository.MentorProfileRepository;
import com.handymanhub.identity.repository.WorkerProfileRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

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

    public Optional<MentorRef> mentorByUserId(Long userId) {
        return mentorProfiles.findByUserId(userId)
                .map(p -> new MentorRef(p.getId(), p.getUserId(), p.getTradeId()));
    }

    private static WorkerRef toRef(WorkerProfile p) {
        return new WorkerRef(p.getId(), p.getUserId(), p.getWorkerId(), p.getSupervisingMentorId());
    }
}
