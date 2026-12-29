package com.handymanhub.assessment;

import com.handymanhub.assessment.model.Assessment;
import com.handymanhub.assessment.model.AssessmentAssignment;
import com.handymanhub.assessment.model.AssignmentStatus;
import com.handymanhub.assessment.repository.AssessmentAssignmentRepository;
import com.handymanhub.assessment.repository.AssessmentRepository;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Read access to assessments for other modules. */
@Service
@Transactional(readOnly = true)
public class AssessmentQueries {

    private final AssessmentAssignmentRepository assignments;
    private final AssessmentRepository assessments;
    private final Clock clock;

    public AssessmentQueries(AssessmentAssignmentRepository assignments, AssessmentRepository assessments,
                             Clock clock) {
        this.assignments = assignments;
        this.assessments = assessments;
        this.clock = clock;
    }

    /** An entry for every id asked for; one with no raters has 0 and an empty list. */
    public Map<UUID, EvidenceRatings> ratingsFor(Collection<UUID> evidenceIds) {
        if (evidenceIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Set<Long>> raters = assignments.findByEvidenceIdIn(evidenceIds).stream()
                .filter(a -> a.getStatus() != AssignmentStatus.CANCELLED)
                .collect(Collectors.groupingBy(AssessmentAssignment::getEvidenceId,
                        Collectors.mapping(AssessmentAssignment::getMentorProfileId, Collectors.toSet())));
        Map<UUID, List<Assessment>> live = assessments.findLive(evidenceIds).stream()
                .collect(Collectors.groupingBy(Assessment::getEvidenceId));
        return evidenceIds.stream().distinct().collect(Collectors.toMap(Function.identity(), id -> {
            Set<Long> assigned = raters.getOrDefault(id, Set.of());
            return new EvidenceRatings(assigned.size(), live.getOrDefault(id, List.of()).stream()
                    .filter(a -> assigned.contains(a.getMentorProfileId()))
                    .map(a -> new RaterAssessment(a.getMentorProfileId(), a.getDecision(), a.getRating(),
                            a.getConfidence(), a.getCreatedAt()))
                    .toList());
        }));
    }

    /** Every assessment there is, live and superseded, oldest first. For the research export. */
    public List<RecordedRating> allRatings() {
        Map<UUID, Map<Long, String>> reasons = assignments.findAll().stream()
                .collect(Collectors.groupingBy(AssessmentAssignment::getEvidenceId,
                        Collectors.toMap(AssessmentAssignment::getMentorProfileId, a -> a.getReason().name())));
        List<Assessment> all = assessments.findAll(Sort.by("createdAt", "id"));
        Set<Long> superseded = all.stream().map(Assessment::getSupersedesId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        return all.stream()
                .map(a -> new RecordedRating(a.getEvidenceId(), a.getMentorProfileId(),
                        reasons.getOrDefault(a.getEvidenceId(), Map.of()).get(a.getMentorProfileId()),
                        a.getDecision(), a.getRating(), a.getConfidence(), a.getCreatedAt(),
                        superseded.contains(a.getId())))
                .toList();
    }

    /** Open assignments now, and those past due: the backlog's open rows and its overdue flag. */
    public OpenAssignments openAssignments() {
        return new OpenAssignments(assignments.countByStatus(AssignmentStatus.OPEN),
                assignments.countByStatusAndDueAtBefore(AssignmentStatus.OPEN, clock.instant()));
    }

    /** How many items the backlog lists as single-rater: one assignment row, whatever its status. */
    public long singleRaterItemCount() {
        return assignments.findSingleRaterEvidenceIds().size();
    }

    /**
     * Every assessment written from {@code from} (inclusive) to {@code to}
     * (exclusive), live and superseded, oldest first, with when its mentor was
     * assigned the item.
     */
    public List<AssessmentTiming> assessmentsBetween(Instant from, Instant to) {
        List<Assessment> written = assessments.findWrittenBetween(from, to);
        if (written.isEmpty()) {
            return List.of();
        }
        Map<UUID, Map<Long, Instant>> assignedAt = assignments.findByEvidenceIdIn(
                        written.stream().map(Assessment::getEvidenceId).collect(Collectors.toSet())).stream()
                .collect(Collectors.groupingBy(AssessmentAssignment::getEvidenceId,
                        Collectors.toMap(AssessmentAssignment::getMentorProfileId,
                                AssessmentAssignment::getAssignedAt)));
        return written.stream()
                .map(a -> new AssessmentTiming(a.getMentorProfileId(),
                        assignedAt.getOrDefault(a.getEvidenceId(), Map.of()).get(a.getMentorProfileId()),
                        a.getCreatedAt(), a.getSupersedesId() != null))
                .toList();
    }
}
