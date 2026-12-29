package com.handymanhub.scoring.service;

import com.handymanhub.assessment.AssessmentQueries;
import com.handymanhub.evidence.EvidenceQueries;
import com.handymanhub.identity.MentorRef;
import com.handymanhub.identity.ProfileDirectory;
import com.handymanhub.identity.User;
import com.handymanhub.identity.UserDirectory;
import com.handymanhub.identity.WorkerRef;
import com.handymanhub.scoring.CollusionCheck;
import com.handymanhub.scoring.CollusionFlag;
import com.handymanhub.scoring.dto.CollusionReportRowDto;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The collusion report (spec 4.6): report only, nothing acts on it. Reads the
 * raw ratings scoring reads (live assessments by raters still assigned, of
 * evidence still submitted), so a withdrawn worker's items drop out.
 */
@Service
public class CollusionReportService {

    private final EvidenceQueries evidence;
    private final AssessmentQueries assessments;
    private final ProfileDirectory profiles;
    private final UserDirectory users;

    public CollusionReportService(EvidenceQueries evidence, AssessmentQueries assessments,
                                  ProfileDirectory profiles, UserDirectory users) {
        this.evidence = evidence;
        this.assessments = assessments;
        this.profiles = profiles;
        this.users = users;
    }

    /** The flagged pairs, by mean excess descending, with the mentor's and the worker's names. */
    @Transactional(readOnly = true)
    public List<CollusionReportRowDto> report() {
        Map<UUID, Long> workerOf = evidence.workerOfSubmitted();
        List<CollusionFlag> flags = CollusionCheck.flag(assessments.ratingsFor(workerOf.keySet()), workerOf);
        if (flags.isEmpty()) {
            return List.of();
        }
        Set<Long> mentorIds = flags.stream().map(CollusionFlag::mentorProfileId).collect(Collectors.toSet());
        Set<Long> workerIds = flags.stream().map(CollusionFlag::workerProfileId).collect(Collectors.toSet());
        Map<Long, Long> mentorUsers = profiles.mentors().stream()
                .filter(m -> mentorIds.contains(m.mentorProfileId()))
                .collect(Collectors.toMap(MentorRef::mentorProfileId, MentorRef::userId));
        Map<Long, Long> workerUsers = profiles.allWorkerProfiles().stream()
                .filter(w -> workerIds.contains(w.workerProfileId()))
                .collect(Collectors.toMap(WorkerRef::workerProfileId, WorkerRef::userId));
        Set<Long> userIds = new HashSet<>(mentorUsers.values());
        userIds.addAll(workerUsers.values());
        Map<Long, User> logins = users.byIds(userIds);
        return flags.stream()
                .map(f -> new CollusionReportRowDto(
                        f.mentorProfileId(), name(logins, mentorUsers.get(f.mentorProfileId())),
                        f.workerProfileId(), name(logins, workerUsers.get(f.workerProfileId())),
                        f.items(), f.meanExcess()))
                .toList();
    }

    private static String name(Map<Long, User> logins, Long userId) {
        User user = userId == null ? null : logins.get(userId);
        return user == null ? null : user.getName();
    }
}
