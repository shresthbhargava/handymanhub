package com.handymanhub.identity.service;

import com.handymanhub.audit.AuditActor;
import com.handymanhub.audit.AuditService;
import com.handymanhub.identity.ConsentMethod;
import com.handymanhub.identity.ConsentRegistry;
import com.handymanhub.identity.ProfileProvisioning;
import com.handymanhub.identity.User;
import com.handymanhub.identity.dto.request.NewAssessorRequestDto;
import com.handymanhub.identity.dto.request.NewMentorRequestDto;
import com.handymanhub.identity.dto.request.NewWorkerRequestDto;
import com.handymanhub.identity.dto.response.AssessorCreatedDto;
import com.handymanhub.identity.dto.response.MentorCreatedDto;
import com.handymanhub.identity.dto.response.WorkerCreatedDto;
import com.handymanhub.identity.model.MentorProfile;
import com.handymanhub.identity.model.WorkerProfile;
import com.handymanhub.identity.repository.MentorProfileRepository;
import com.handymanhub.identity.repository.UserRepository;
import com.handymanhub.identity.repository.WorkerProfileRepository;
import com.handymanhub.shared.ConflictException;
import com.handymanhub.shared.ResourceNotFoundException;
import com.handymanhub.shared.ShowableText;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * How the pilot coordinator creates and maintains staff accounts. Each method is
 * one transaction, so a rejected request leaves no half-made account behind.
 */
@Service
public class OnboardingService {

    private final UserRepository userRepository;
    private final WorkerProfileRepository workerProfileRepository;
    private final MentorProfileRepository mentorProfileRepository;
    private final ProfileProvisioning profiles;
    private final ConsentRegistry consents;
    private final RefreshTokenService refreshTokenService;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;

    public OnboardingService(UserRepository userRepository,
                             WorkerProfileRepository workerProfileRepository,
                             MentorProfileRepository mentorProfileRepository,
                             ProfileProvisioning profiles,
                             ConsentRegistry consents,
                             RefreshTokenService refreshTokenService,
                             PasswordEncoder passwordEncoder,
                             AuditService auditService) {
        this.userRepository = userRepository;
        this.workerProfileRepository = workerProfileRepository;
        this.mentorProfileRepository = mentorProfileRepository;
        this.profiles = profiles;
        this.consents = consents;
        this.refreshTokenService = refreshTokenService;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
    }

    @Transactional
    public MentorCreatedDto onboardMentor(User admin, NewMentorRequestDto request) {
        User user = createPinUser(request.name(), request.phone(), request.pin(), User.Role.MENTOR);
        MentorProfile profile = profiles.createMentorProfile(
                user.getId(), request.tradeId(), request.yearsExperience());
        audit(admin, "MENTOR_ONBOARDED", "mentor_profile", String.valueOf(profile.getId()),
                Map.of("tradeId", request.tradeId()));
        return new MentorCreatedDto(user.getId(), profile.getId());
    }

    @Transactional
    public AssessorCreatedDto onboardAssessor(User admin, NewAssessorRequestDto request) {
        User user = createPinUser(request.name(), request.phone(), request.pin(), User.Role.ASSESSOR);
        audit(admin, "ASSESSOR_ONBOARDED", "user", String.valueOf(user.getId()), Map.of());
        return new AssessorCreatedDto(user.getId());
    }

    @Transactional
    public WorkerCreatedDto onboardWorker(User admin, NewWorkerRequestDto request) {
        User user = createPinUser(request.name(), request.phone(), request.pin(), User.Role.WORKER);
        WorkerProfile profile = profiles.linkWorker(user.getId(), request.workerId(),
                request.supervisingMentorProfileId(), request.district(), request.preferredLanguage());
        NewWorkerRequestDto.ConsentDto consent = request.consent();
        consents.record(user.getId(), consent.version(), consent.language(),
                ConsentMethod.valueOf(consent.method()), consent.witnessUserId());
        audit(admin, "WORKER_ONBOARDED", "worker_profile", String.valueOf(profile.getId()), Map.of());
        return new WorkerCreatedDto(user.getId(), profile.getId());
    }

    /** Affects only assignments made from now on. */
    @Transactional
    public void changeSupervisor(User admin, Long workerProfileId, Long mentorProfileId) {
        WorkerProfile profile = workerProfileRepository.findById(workerProfileId)
                .orElseThrow(() -> new ResourceNotFoundException("Worker profile", workerProfileId));
        if (!mentorProfileRepository.existsById(mentorProfileId)) {
            throw new IllegalArgumentException("Mentor profile not found: " + mentorProfileId);
        }
        Map<String, Object> details = new HashMap<>();
        details.put("previousMentorProfileId", profile.getSupervisingMentorId());
        details.put("mentorProfileId", mentorProfileId);
        profile.setSupervisingMentorId(mentorProfileId);
        audit(admin, "SUPERVISOR_CHANGED", "worker_profile", String.valueOf(workerProfileId), details);
    }

    /** Sets a new PIN, clears any lockout and signs the user out of their devices. */
    @Transactional
    public void resetPin(User admin, Long userId, String pin) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User", userId));
        if (!PinLoginService.PIN_ROLES.contains(user.getRole())) {
            throw new IllegalArgumentException("Only workers, mentors and assessors have a PIN");
        }
        // Not save(user): that would write the whole row, including a stale lock state.
        userRepository.resetPin(userId, passwordEncoder.encode(pin));
        refreshTokenService.revokeAllFor(userId);
        // A worker's raw id must not appear in the audit log.
        String entityId = user.getRole() == User.Role.WORKER
                ? auditService.workerPseudonym(userId)
                : String.valueOf(userId);
        audit(admin, "PIN_RESET", "user", entityId, Map.of());
    }

    private User createPinUser(String typedName, String phone, String pin, User.Role role) {
        // The passport's rule: a name that could display as something else is
        // refused here, before anything is created.
        String name = ShowableText.nfc(typedName);
        if (!ShowableText.isShowable(name)) {
            throw new IllegalArgumentException(ShowableText.NAME_PROBLEM);
        }
        if (userRepository.findByPhone(phone).isPresent()) {
            throw phoneTaken();
        }
        User user = User.builder()
                .name(name)
                // These accounts never log in by password, so nobody knows it.
                .password(passwordEncoder.encode(UUID.randomUUID().toString()))
                .role(role)
                .build();
        user.setPhone(phone);
        user.setPinHash(passwordEncoder.encode(pin));
        try {
            return userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            // Another request took the phone between the check and the insert. The
            // request is validated, so the unique phone is what can fail here.
            throw phoneTaken();
        }
    }

    private static ConflictException phoneTaken() {
        return new ConflictException("Phone already registered");
    }

    private void audit(User admin, String action, String entityType, String entityId,
                       Map<String, Object> details) {
        auditService.record(new AuditActor(admin.getId(), admin.getRole().name()),
                action, entityType, entityId, details);
    }
}
