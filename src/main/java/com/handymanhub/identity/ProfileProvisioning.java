package com.handymanhub.identity;

import com.handymanhub.catalogue.TradeCatalogue;
import com.handymanhub.identity.model.MentorProfile;
import com.handymanhub.identity.model.WorkerProfile;
import com.handymanhub.identity.repository.MentorProfileRepository;
import com.handymanhub.identity.repository.UserRepository;
import com.handymanhub.identity.repository.WorkerProfileRepository;
import com.handymanhub.shared.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.Set;

/**
 * Creates mentor profiles and links worker logins to their marketplace
 * listings. Phase 1's admin onboarding endpoint calls this; nothing else
 * creates profiles.
 *
 * Every rule is checked before inserting, so a mistake gets a clear 400
 * instead of a 500 from a database constraint. The database keeps the same
 * rules as unique keys and foreign keys, for the case of two requests racing.
 */
@Service
public class ProfileProvisioning {

    private static final Set<String> SUPPORTED_LANGUAGES = Set.of("hi", "en");

    private final UserRepository userRepository;
    private final WorkerProfileRepository workerProfileRepository;
    private final MentorProfileRepository mentorProfileRepository;
    private final TradeCatalogue tradeCatalogue;
    private final WorkerListingLookup workerListingLookup;

    public ProfileProvisioning(UserRepository userRepository,
                               WorkerProfileRepository workerProfileRepository,
                               MentorProfileRepository mentorProfileRepository,
                               TradeCatalogue tradeCatalogue,
                               WorkerListingLookup workerListingLookup) {
        this.userRepository = userRepository;
        this.workerProfileRepository = workerProfileRepository;
        this.mentorProfileRepository = mentorProfileRepository;
        this.tradeCatalogue = tradeCatalogue;
        this.workerListingLookup = workerListingLookup;
    }

    @Transactional
    public MentorProfile createMentorProfile(Long userId, Long tradeId, int yearsExperience) {
        requireRole(userId, User.Role.MENTOR);
        if (!tradeCatalogue.tradeExists(tradeId)) {
            throw new IllegalArgumentException("Trade not found: " + tradeId);
        }
        if (yearsExperience < 0) {
            throw new IllegalArgumentException("Years of experience cannot be negative");
        }
        if (mentorProfileRepository.existsByUserId(userId)) {
            throw new IllegalArgumentException("User " + userId + " already has a mentor profile");
        }

        MentorProfile profile = new MentorProfile();
        profile.setUserId(userId);
        profile.setTradeId(tradeId);
        profile.setYearsExperience(yearsExperience);
        return mentorProfileRepository.save(profile);
    }

    @Transactional
    public WorkerProfile linkWorker(Long userId, Long workerId, Long supervisingMentorProfileId,
                                    String district, String preferredLanguage) {
        requireRole(userId, User.Role.WORKER);
        if (!SUPPORTED_LANGUAGES.contains(preferredLanguage)) {
            throw new IllegalArgumentException("Unsupported language: " + preferredLanguage);
        }
        if (!workerListingLookup.workerExists(workerId)) {
            throw new IllegalArgumentException("Worker not found: " + workerId);
        }
        if (supervisingMentorProfileId != null && !mentorProfileRepository.existsById(supervisingMentorProfileId)) {
            throw new IllegalArgumentException("Mentor profile not found: " + supervisingMentorProfileId);
        }
        if (workerProfileRepository.existsByUserId(userId)) {
            throw new IllegalArgumentException("User " + userId + " already has a worker profile");
        }
        if (workerProfileRepository.existsByWorkerId(workerId)) {
            throw new IllegalArgumentException("Worker " + workerId + " is already linked to a login");
        }

        WorkerProfile profile = new WorkerProfile();
        profile.setUserId(userId);
        profile.setWorkerId(workerId);
        profile.setSupervisingMentorId(supervisingMentorProfileId);
        profile.setDistrict(district);
        profile.setPreferredLanguage(preferredLanguage);
        return workerProfileRepository.save(profile);
    }

    @Transactional(readOnly = true)
    public Optional<WorkerProfile> findWorkerProfileByUserId(Long userId) {
        return workerProfileRepository.findByUserId(userId);
    }

    private void requireRole(Long userId, User.Role role) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + userId));
        if (user.getRole() != role) {
            throw new IllegalArgumentException("User " + userId + " is not a " + role.name());
        }
    }
}
