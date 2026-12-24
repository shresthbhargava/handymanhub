package com.handymanhub.assessment.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.assessment.AssessmentQueries;
import com.handymanhub.assessment.AssessmentRecorded;
import com.handymanhub.assessment.Decision;
import com.handymanhub.assessment.EvidenceRatings;
import com.handymanhub.assessment.RaterAssessment;
import com.handymanhub.assessment.dto.AssessmentDto;
import com.handymanhub.assessment.dto.AssessmentRequestDto;
import com.handymanhub.assessment.dto.MyEvidenceDto;
import com.handymanhub.assessment.dto.QueueItemDto;
import com.handymanhub.assessment.model.Assessment;
import com.handymanhub.assessment.model.AssessmentAssignment;
import com.handymanhub.assessment.model.AssignmentStatus;
import com.handymanhub.assessment.repository.AssessmentAssignmentRepository;
import com.handymanhub.assessment.repository.AssessmentRepository;
import com.handymanhub.audit.AuditActor;
import com.handymanhub.audit.AuditService;
import com.handymanhub.catalogue.TaskInfo;
import com.handymanhub.catalogue.TradeCatalogue;
import com.handymanhub.evidence.EvidenceQueries;
import com.handymanhub.evidence.EvidenceSummary;
import com.handymanhub.identity.MentorRef;
import com.handymanhub.identity.ProfileDirectory;
import com.handymanhub.identity.User;
import com.handymanhub.identity.WorkerRef;
import com.handymanhub.shared.ConflictException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class AssessmentService {

    private static final Duration PHOTO_URL_TTL = Duration.ofMinutes(5);
    // Fits the TEXT column even if every character takes 4 bytes.
    private static final int MAX_RUBRIC_CHARS = 10_000;

    private final AssessmentAssignmentRepository assignments;
    private final AssessmentRepository assessments;
    private final AssessmentQueries queries;
    private final EvidenceQueries evidence;
    private final ProfileDirectory profiles;
    private final TradeCatalogue catalogue;
    private final AuditService auditService;
    private final ApplicationEventPublisher events;
    private final ObjectMapper json;
    private final Clock clock;

    public AssessmentService(AssessmentAssignmentRepository assignments,
                             AssessmentRepository assessments,
                             AssessmentQueries queries,
                             EvidenceQueries evidence,
                             ProfileDirectory profiles,
                             TradeCatalogue catalogue,
                             AuditService auditService,
                             ApplicationEventPublisher events,
                             ObjectMapper json,
                             Clock clock) {
        this.assignments = assignments;
        this.assessments = assessments;
        this.queries = queries;
        this.evidence = evidence;
        this.profiles = profiles;
        this.catalogue = catalogue;
        this.auditService = auditService;
        this.events = events;
        this.json = json;
        this.clock = clock;
    }

    /** The caller's open assignments, soonest due first. */
    @Transactional(readOnly = true)
    public List<QueueItemDto> queue(User actor) {
        Instant now = clock.instant();
        return assignments.findByMentorProfileIdAndStatusOrderByDueAtAscIdAsc(
                        mentorOf(actor).mentorProfileId(), AssignmentStatus.OPEN).stream()
                .map(assignment -> queueItem(assignment, now))
                .toList();
    }

    /** Records the caller's verdict, or their revision of it. */
    // The evidence row is share-locked first: the new assessment's foreign key
    // locks it anyway, and a withdrawal locks evidence before assignments, so
    // taking it later could deadlock. Then the assignment, so that one mentor's
    // concurrent requests take turns; READ_COMMITTED lets the second see what
    // the first wrote.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AssessmentDto record(UUID evidenceId, User actor, AssessmentRequestDto request) {
        Long mentorProfileId = mentorOf(actor).mentorProfileId();
        Optional<EvidenceSummary> found = evidence.lockedSummary(evidenceId);
        AssessmentAssignment assignment = assignments.findForUpdate(evidenceId, mentorProfileId)
                .orElseThrow(AssessmentService::notAssigned);
        EvidenceSummary item = found
                .orElseThrow(() -> new IllegalStateException("No evidence " + evidenceId));
        // Before the assignment's status: a withdrawal cancels it, and the mentor
        // should hear why.
        if (item.status().equals("WITHDRAWN")) {
            throw new ConflictException("Evidence was withdrawn");
        }
        if (assignment.getStatus() == AssignmentStatus.CANCELLED) {
            throw notAssigned();
        }
        if (item.capturedByUserId().equals(actor.getId())) {
            throw new AccessDeniedException("You cannot assess evidence you captured");
        }

        String comment = request.comment() == null || request.comment().isBlank() ? null : request.comment();
        if (request.decision() == Decision.APPROVED) {
            if (request.rating() == null) {
                throw new IllegalArgumentException("rating is required for APPROVED");
            }
        } else {
            if (request.rating() != null) {
                throw new IllegalArgumentException("rating is only for APPROVED");
            }
            if (comment == null) {
                throw new IllegalArgumentException("comment is required for " + request.decision());
            }
        }
        String rubricScores = rubricJson(request.rubricScores());

        Long live = assessments.findLive(List.of(evidenceId)).stream()
                .filter(a -> a.getMentorProfileId().equals(mentorProfileId))
                .map(Assessment::getId)
                .findFirst()
                .orElse(null);
        if (!Objects.equals(live, request.supersedesId())) {
            throw new ConflictException(request.supersedesId() == null
                    ? "Already assessed; send supersedesId to revise"
                    : "supersedesId is not your current assessment of this evidence");
        }

        Assessment saved = assessments.save(new Assessment(evidenceId, mentorProfileId, request.decision(),
                request.rating(), request.confidence(), rubricScores, comment, request.supersedesId(),
                clock.instant().truncatedTo(ChronoUnit.MICROS)));
        assignment.done();
        auditService.record(new AuditActor(actor.getId(), actor.getRole().name()),
                "ASSESSMENT_RECORDED", "assessment", saved.getId().toString(),
                Map.of("evidenceId", evidenceId, "decision", saved.getDecision().name()));
        events.publishEvent(new AssessmentRecorded(saved.getId(), evidenceId, mentorProfileId, saved.getDecision()));
        return new AssessmentDto(saved.getId(), evidenceId, saved.getDecision(), saved.getRating(),
                saved.getConfidence(), saved.getComment(), saved.getSupersedesId(), saved.getCreatedAt());
    }

    /** The caller's own items, with the outcome of those that have settled. */
    @Transactional(readOnly = true)
    public List<MyEvidenceDto> myEvidence(User actor) {
        WorkerRef worker = profiles.workerByUserId(actor.getId())
                .orElseThrow(() -> new AccessDeniedException("You have no worker profile"));
        List<EvidenceSummary> items = evidence.listForWorker(worker.workerProfileId());
        List<UUID> ids = items.stream().map(EvidenceSummary::id).toList();
        Map<UUID, EvidenceRatings> ratings = queries.ratingsFor(ids);
        Map<UUID, List<Assessment>> live = assessments.findLive(ids).stream()
                .collect(Collectors.groupingBy(Assessment::getEvidenceId));
        Instant now = clock.instant();
        return items.stream()
                .map(item -> new MyEvidenceDto(item.id(), item.taskId(), item.captureMode(), item.status(),
                        item.deviceCapturedAt(), item.serverReceivedAt(), item.submittedAt(), item.note(),
                        outcome(item, ratings.get(item.id()), live.getOrDefault(item.id(), List.of()), now)))
                .toList();
    }

    private static MyEvidenceDto.Outcome outcome(EvidenceSummary item, EvidenceRatings ratings,
                                                 List<Assessment> live, Instant now) {
        if (!item.status().equals("SUBMITTED") || !ratings.isSettled(item.submittedAt(), now)) {
            return null;
        }
        List<RaterAssessment> latest = ratings.latestPerRater();
        OptionalDouble mean = latest.stream()
                .filter(r -> r.decision() == Decision.APPROVED)
                .mapToInt(RaterAssessment::rating)
                .average();
        Set<Long> counted = latest.stream().map(RaterAssessment::mentorProfileId).collect(Collectors.toSet());
        List<String> comments = live.stream()
                .filter(a -> counted.contains(a.getMentorProfileId()))
                .map(Assessment::getComment)
                .filter(Objects::nonNull)
                .toList();
        return new MyEvidenceDto.Outcome(latest.stream().map(RaterAssessment::decision).toList(),
                mean.isPresent() ? mean.getAsDouble() : null, comments);
    }

    private QueueItemDto queueItem(AssessmentAssignment assignment, Instant now) {
        EvidenceSummary item = evidence.summary(assignment.getEvidenceId())
                .orElseThrow(() -> new IllegalStateException("No evidence " + assignment.getEvidenceId()));
        TaskInfo task = catalogue.findTask(item.taskId())
                .orElseThrow(() -> new IllegalStateException("No task " + item.taskId()));
        return new QueueItemDto(assignment.getId(), item.id(),
                new QueueItemDto.Task(task.code(), task.nameEn(), task.nameHi(), task.rubricJson()),
                item.captureMode(), item.deviceCapturedAt(), item.serverReceivedAt(), item.note(),
                assignment.getDueAt(), assignment.getDueAt().isBefore(now),
                evidence.photoUrls(item.id(), PHOTO_URL_TTL));
    }

    private static AccessDeniedException notAssigned() {
        return new AccessDeniedException("You are not assigned to this evidence");
    }

    private MentorRef mentorOf(User actor) {
        return profiles.mentorByUserId(actor.getId())
                .orElseThrow(() -> new AccessDeniedException("You have no mentor profile"));
    }

    private String rubricJson(Map<String, Object> scores) {
        if (scores == null) {
            return null;
        }
        try {
            String text = json.writeValueAsString(scores);
            if (text.length() > MAX_RUBRIC_CHARS) {
                throw new IllegalArgumentException("rubricScores is too large");
            }
            return text;
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
