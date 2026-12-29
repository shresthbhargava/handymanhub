package com.handymanhub.assessment.service;

import com.handymanhub.assessment.dto.AssessmentBacklogDto;
import com.handymanhub.assessment.model.AssessmentAssignment;
import com.handymanhub.assessment.model.AssignmentReason;
import com.handymanhub.assessment.model.AssignmentStatus;
import com.handymanhub.assessment.repository.AssessmentAssignmentRepository;
import com.handymanhub.audit.AuditActor;
import com.handymanhub.audit.AuditService;
import com.handymanhub.evidence.EvidenceQueries;
import com.handymanhub.evidence.EvidenceSubmitted;
import com.handymanhub.identity.MentorRef;
import com.handymanhub.identity.ProfileDirectory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class AssignmentService {

    private static final Duration DUE_AFTER = Duration.ofHours(72);

    private final AssessmentAssignmentRepository assignments;
    private final ProfileDirectory profiles;
    private final EvidenceQueries evidence;
    private final SecondRaterSampler sampler;
    private final AuditService auditService;
    private final Clock clock;

    public AssignmentService(AssessmentAssignmentRepository assignments,
                             ProfileDirectory profiles,
                             EvidenceQueries evidence,
                             SecondRaterSampler sampler,
                             AuditService auditService,
                             Clock clock) {
        this.assignments = assignments;
        this.profiles = profiles;
        this.evidence = evidence;
        this.sampler = sampler;
        this.auditService = auditService;
        this.clock = clock;
    }

    /**
     * Assigns mentors of the task's trade. A plain listener on purpose: it runs
     * in the submit transaction, so both commit or neither does. That
     * transaction is READ_COMMITTED, which the load counts below rely on.
     */
    @EventListener
    public void assign(EvidenceSubmitted submitted) {
        // The lock comes first: the loads below must include what a concurrent
        // submission of the same trade committed while this one waited.
        List<MentorRef> mentors = profiles.lockMentorsOfTrade(submitted.tradeId());
        Set<Long> alreadyAssigned = new HashSet<>();
        assignments.findByEvidenceId(submitted.evidenceId())
                .forEach(a -> alreadyAssigned.add(a.getMentorProfileId()));

        // Nobody assesses what they captured themselves.
        List<Long> eligible = new ArrayList<>(mentors.stream()
                .filter(m -> !m.userId().equals(submitted.capturedByUserId()))
                .map(MentorRef::mentorProfileId)
                .filter(id -> !alreadyAssigned.contains(id))
                .toList());
        // Least loaded first, then lowest id; each role takes the next one.
        Map<Long, Long> load = new HashMap<>();
        eligible.forEach(id -> load.put(id,
                assignments.countByMentorProfileIdAndStatus(id, AssignmentStatus.OPEN)));
        eligible.sort(Comparator.<Long, Long>comparing(load::get).thenComparing(Comparator.naturalOrder()));

        Map<AssignmentReason, Long> chosen = new LinkedHashMap<>();
        // Whether the item wants a second rater, eligible or not (spec §4.3 rule 4).
        boolean secondWanted = false;
        Long supervisor = submitted.supervisingMentorProfileId();
        if (supervisor != null && eligible.remove(supervisor)) {
            // A supervisor's judgement is never the only one.
            chosen.put(AssignmentReason.PRIMARY, supervisor);
            secondWanted = true;
            if (!eligible.isEmpty()) {
                chosen.put(AssignmentReason.SECOND_RATER, eligible.get(0));
            }
        } else if (!eligible.isEmpty()) {
            chosen.put(AssignmentReason.PRIMARY, eligible.remove(0));
            secondWanted = sampler.sampleForAudit(submitted.evidenceId());
            if (secondWanted && !eligible.isEmpty()) {
                chosen.put(AssignmentReason.AUDIT, eligible.get(0));
            }
        }

        if (chosen.isEmpty()) {
            audit("EVIDENCE_UNASSIGNED", submitted.evidenceId(), Map.of());
            return;
        }
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Instant dueAt = submitted.submittedAt().plus(DUE_AFTER);
        boolean wanted = secondWanted;
        chosen.forEach((reason, mentorProfileId) -> {
            AssessmentAssignment assignment = new AssessmentAssignment(
                    submitted.evidenceId(), mentorProfileId, reason, now, dueAt);
            if (wanted && reason == AssignmentReason.PRIMARY) {
                assignment.wantSecondRater();
            }
            assignments.save(assignment);
            audit("ASSIGNED", submitted.evidenceId(), Map.of(
                    "mentorProfileId", mentorProfileId, "reason", reason.name(), "dueAt", dueAt.toString()));
        });
    }

    /** What the pilot coordinator has to chase. */
    @Transactional(readOnly = true)
    public AssessmentBacklogDto backlog() {
        Instant now = clock.instant();
        List<AssessmentBacklogDto.Open> open = assignments
                .findByStatusOrderByDueAtAscIdAsc(AssignmentStatus.OPEN).stream()
                .map(a -> new AssessmentBacklogDto.Open(a.getEvidenceId(), a.getMentorProfileId(),
                        a.getReason().name(), a.getDueAt(), a.getDueAt().isBefore(now)))
                .toList();
        Set<UUID> assigned = new HashSet<>(assignments.findAssignedEvidenceIds());
        List<UUID> unassigned = evidence.submittedEvidenceIds().stream()
                .filter(id -> !assigned.contains(id))
                .toList();
        return new AssessmentBacklogDto(open, assignments.findSingleRaterEvidenceIds(), unassigned);
    }

    private void audit(String action, UUID evidenceId, Map<String, Object> details) {
        auditService.record(AuditActor.system(), action, "evidence", evidenceId.toString(), details);
    }
}
