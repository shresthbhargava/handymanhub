package com.handymanhub.identity.controller;

import com.handymanhub.identity.ConsentRegistry;
import com.handymanhub.identity.MentorRef;
import com.handymanhub.identity.ProfileDirectory;
import com.handymanhub.identity.User;
import com.handymanhub.identity.UserDirectory;
import com.handymanhub.identity.WorkerRef;
import com.handymanhub.identity.dto.response.MentorSummaryDto;
import com.handymanhub.identity.dto.response.MyProfileDto;
import com.handymanhub.identity.dto.response.PilotWorkerDto;
import com.handymanhub.identity.model.WorkerProfile;
import com.handymanhub.identity.repository.WorkerProfileRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

// Who may call each of these is set in SecurityConfig.
@Tag(name = "Profiles", description = "The caller's own profile, and the lists the pilot app picks from")
@RestController
@RequestMapping("/api/v1")
public class ProfileController {

    private final ProfileDirectory profiles;
    private final UserDirectory users;
    private final WorkerProfileRepository workerProfiles;
    private final ConsentRegistry consents;

    public ProfileController(ProfileDirectory profiles, UserDirectory users,
                             WorkerProfileRepository workerProfiles, ConsentRegistry consents) {
        this.consents = consents;
        this.profiles = profiles;
        this.users = users;
        this.workerProfiles = workerProfiles;
    }

    @Operation(summary = "The caller's own profile")
    @GetMapping("/me/profile")
    public MyProfileDto me(@AuthenticationPrincipal User user) {
        WorkerProfile worker = user.getRole() == User.Role.WORKER
                ? workerProfiles.findByUserId(user.getId()).orElse(null) : null;
        MentorRef mentor = user.getRole() == User.Role.MENTOR
                ? profiles.mentorByUserId(user.getId()).orElse(null) : null;
        return new MyProfileDto(user.getId(), user.getRole().name(), user.getName(),
                worker == null ? null : worker.getId(),
                worker == null ? null : worker.getPreferredLanguage(),
                worker == null ? null : worker.getDistrict(),
                mentor == null ? null : mentor.mentorProfileId(),
                mentor == null ? null : mentor.tradeId());
    }

    @Operation(summary = "Workers in the pilot, by name", description = "Withdrawn workers are left out.")
    @GetMapping("/pilot/workers")
    public List<PilotWorkerDto> workers(@AuthenticationPrincipal User caller) {
        List<WorkerRef> workers = profiles.activeWorkers();
        Map<Long, String> versions = caller.getRole() == User.Role.ADMIN
                ? consents.activeVersions(workers.stream().map(WorkerRef::userId).toList()) : Map.of();
        Map<Long, User> logins = users.byIds(workers.stream().map(WorkerRef::userId).toList());
        Map<Long, String> districts = workerProfiles
                .findAllById(workers.stream().map(WorkerRef::workerProfileId).toList()).stream()
                .collect(Collectors.toMap(WorkerProfile::getId, WorkerProfile::getDistrict));
        return workers.stream()
                .map(w -> new PilotWorkerDto(w.workerProfileId(), w.userId(), w.workerListingId(),
                        logins.get(w.userId()).getName(), districts.get(w.workerProfileId()),
                        w.supervisingMentorProfileId(), versions.get(w.userId())))
                .sorted(byName(PilotWorkerDto::name, PilotWorkerDto::workerProfileId))
                .toList();
    }

    @Operation(summary = "Mentors, by name")
    @GetMapping("/admin/mentors")
    public List<MentorSummaryDto> mentors() {
        List<MentorRef> mentors = profiles.mentors();
        Map<Long, User> logins = users.byIds(mentors.stream().map(MentorRef::userId).toList());
        return mentors.stream()
                .map(m -> new MentorSummaryDto(m.mentorProfileId(), m.userId(),
                        logins.get(m.userId()).getName(), m.tradeId()))
                .sorted(byName(MentorSummaryDto::name, MentorSummaryDto::mentorProfileId))
                .toList();
    }

    // Ignoring case, as a reader would; the id keeps namesakes in a stable order.
    private static <T> Comparator<T> byName(Function<T, String> name, Function<T, Long> id) {
        return Comparator.comparing(name, String.CASE_INSENSITIVE_ORDER).thenComparing(id);
    }
}
