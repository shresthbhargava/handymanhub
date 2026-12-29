package com.handymanhub.pilot.service;

import com.handymanhub.assessment.AssessmentQueries;
import com.handymanhub.assessment.AssessmentTiming;
import com.handymanhub.assessment.OpenAssignments;
import com.handymanhub.evidence.EvidenceQueries;
import com.handymanhub.identity.ConsentRegistry;
import com.handymanhub.identity.MentorRef;
import com.handymanhub.identity.ProfileDirectory;
import com.handymanhub.identity.User;
import com.handymanhub.identity.UserDirectory;
import com.handymanhub.pilot.PracticalTests;
import com.handymanhub.pilot.dto.OpsReportDto;
import com.handymanhub.scoring.BiasModel;
import com.handymanhub.scoring.BiasModelService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** The pilot coordinator's weekly operations report (spec §6). */
@Service
public class OpsReportService {

    static final int MIN_DAYS = 1;
    static final int MAX_DAYS = 90;
    private static final Duration STALE_DRAFT_AGE = Duration.ofHours(24);
    private static final double NANOS_PER_HOUR = Duration.ofHours(1).toNanos();

    private final EvidenceQueries evidence;
    private final AssessmentQueries assessments;
    private final PracticalTests practicalTests;
    private final ConsentRegistry consents;
    private final ProfileDirectory profiles;
    private final UserDirectory users;
    private final BiasModelService biasModels;
    private final Clock clock;

    public OpsReportService(EvidenceQueries evidence, AssessmentQueries assessments, PracticalTests practicalTests,
                            ConsentRegistry consents, ProfileDirectory profiles, UserDirectory users,
                            BiasModelService biasModels, Clock clock) {
        this.evidence = evidence;
        this.assessments = assessments;
        this.practicalTests = practicalTests;
        this.consents = consents;
        this.profiles = profiles;
        this.users = users;
        this.biasModels = biasModels;
        this.clock = clock;
    }

    /** The last {@code days} days, 1 to 90, up to now. */
    @Transactional(readOnly = true)
    public OpsReportDto report(int days) {
        if (days < MIN_DAYS || days > MAX_DAYS) {
            throw new IllegalArgumentException("days must be from " + MIN_DAYS + " to " + MAX_DAYS);
        }
        // Microseconds, the precision of the columns it is compared with.
        Instant to = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Instant from = to.minus(Duration.ofDays(days));
        List<AssessmentTiming> written = assessments.assessmentsBetween(from, to);
        OpenAssignments open = assessments.openAssignments(to);
        BiasModel model = biasModels.current();
        return new OpsReportDto(days, from, to,
                evidence.submittedBetween(from, to),
                written.size(),
                open.open(),
                open.overdue(),
                assessments.needsSecondRaterCount(),
                evidence.staleDrafts(to.minus(STALE_DRAFT_AGE)),
                practicalTests.recordedBetween(from, to),
                consents.withdrawalsBetween(from, to),
                model.label(),
                model.computedAt(),
                turnaround(written));
    }

    /** The same report, one figure per row; a per-mentor figure names the mentor. */
    @Transactional(readOnly = true)
    public String csv(int days) {
        OpsReportDto r = report(days);
        Csv csv = new Csv("metric", "mentor_profile_id", "mentor_name", "value");
        csv.row("days", null, null, r.days());
        csv.row("from", null, null, r.from());
        csv.row("to", null, null, r.to());
        csv.row("evidence_submitted", null, null, r.evidenceSubmitted());
        csv.row("assessments_recorded", null, null, r.assessmentsRecorded());
        csv.row("open_assignments", null, null, r.openAssignments());
        csv.row("overdue_assignments", null, null, r.overdueAssignments());
        csv.row("needs_second_rater", null, null, r.needsSecondRater());
        csv.row("stale_drafts", null, null, r.staleDrafts());
        csv.row("practical_tests_recorded", null, null, r.practicalTestsRecorded());
        csv.row("consent_withdrawals", null, null, r.consentWithdrawals());
        csv.row("bias_model", null, null, r.biasModel());
        csv.row("bias_model_computed_at", null, null, r.biasModelComputedAt());
        csv.row("turnaround_assessments", null, null, r.turnaround().assessments());
        csv.row("turnaround_median_hours", null, null, r.turnaround().medianHours());
        for (OpsReportDto.MentorTurnaround m : r.turnaround().perMentor()) {
            csv.row("mentor_turnaround_assessments", m.mentorProfileId(), m.mentorName(), m.assessments());
            csv.row("mentor_turnaround_median_hours", m.mentorProfileId(), m.mentorName(), m.medianHours());
        }
        return csv.toString();
    }

    private OpsReportDto.Turnaround turnaround(List<AssessmentTiming> written) {
        // Every mentor with an assessment in the window, revisions included, lowest id first.
        Map<Long, List<Double>> hoursByMentor = new TreeMap<>();
        List<Double> all = new ArrayList<>();
        for (AssessmentTiming a : written) {
            List<Double> hours = hoursByMentor.computeIfAbsent(a.mentorProfileId(), id -> new ArrayList<>());
            // A revision is not a turnaround; nor is an assessment whose assignment is gone.
            if (!a.supersedes() && a.assignedAt() != null) {
                double h = Duration.between(a.assignedAt(), a.assessedAt()).toNanos() / NANOS_PER_HOUR;
                hours.add(h);
                all.add(h);
            }
        }
        Map<Long, String> names = mentorNames(hoursByMentor.keySet());
        List<OpsReportDto.MentorTurnaround> perMentor = hoursByMentor.entrySet().stream()
                .map(e -> new OpsReportDto.MentorTurnaround(e.getKey(), names.get(e.getKey()),
                        e.getValue().size(), median(e.getValue())))
                .toList();
        return new OpsReportDto.Turnaround(median(all), all.size(), perMentor);
    }

    /** Mentor profile id → the mentor's name, from their login. */
    private Map<Long, String> mentorNames(Set<Long> mentorProfileIds) {
        if (mentorProfileIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, Long> userIds = profiles.mentors().stream()
                .filter(m -> mentorProfileIds.contains(m.mentorProfileId()))
                .collect(Collectors.toMap(MentorRef::mentorProfileId, MentorRef::userId));
        Map<Long, User> logins = users.byIds(userIds.values());
        return userIds.entrySet().stream()
                .filter(e -> logins.containsKey(e.getValue()))
                .collect(Collectors.toMap(Map.Entry::getKey, e -> logins.get(e.getValue()).getName()));
    }

    /** In Java, as MySQL has no MEDIAN. An even count takes the mean of the middle two; none gives null. */
    static Double median(List<Double> values) {
        if (values.isEmpty()) {
            return null;
        }
        double[] sorted = values.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        int mid = sorted.length / 2;
        return sorted.length % 2 == 1 ? sorted[mid] : (sorted[mid - 1] + sorted[mid]) / 2;
    }
}
