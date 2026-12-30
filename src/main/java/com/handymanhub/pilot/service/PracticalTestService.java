package com.handymanhub.pilot.service;

import com.handymanhub.audit.AuditActor;
import com.handymanhub.audit.AuditService;
import com.handymanhub.catalogue.TradeCatalogue;
import com.handymanhub.identity.ConsentRegistry;
import com.handymanhub.identity.ProfileDirectory;
import com.handymanhub.identity.User;
import com.handymanhub.identity.WorkerRef;
import com.handymanhub.pilot.dto.PracticalTestDto;
import com.handymanhub.pilot.dto.PracticalTestRequestDto;
import com.handymanhub.pilot.model.PracticalTest;
import com.handymanhub.pilot.repository.PracticalTestRepository;
import com.handymanhub.shared.ConflictException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

@Service
public class PracticalTestService {

    private final PracticalTestRepository tests;
    private final ProfileDirectory profiles;
    private final TradeCatalogue catalogue;
    private final ConsentRegistry consents;
    private final AuditService audit;
    private final Clock clock;

    public PracticalTestService(PracticalTestRepository tests, ProfileDirectory profiles,
                                TradeCatalogue catalogue, ConsentRegistry consents,
                                AuditService audit, Clock clock) {
        this.tests = tests;
        this.profiles = profiles;
        this.catalogue = catalogue;
        this.consents = consents;
        this.audit = audit;
        this.clock = clock;
    }

    // The worker's row is locked before the consent check, so that a result can't
    // land behind a withdrawal with its notes; READ_COMMITTED to see it.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PracticalTestDto record(User assessor, PracticalTestRequestDto request) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        // The columns hold microseconds.
        Instant conductedAt = request.conductedAt().truncatedTo(ChronoUnit.MICROS);
        if (conductedAt.isAfter(now)) {
            throw new IllegalArgumentException("conductedAt cannot be in the future");
        }
        WorkerRef worker = profiles.workerByProfileId(request.workerProfileId())
                .orElseThrow(() -> new IllegalArgumentException("Unknown worker"));
        if (catalogue.findTask(request.taskId()).isEmpty()) {
            throw new IllegalArgumentException("Unknown task");
        }
        consents.lockWorker(worker.userId());
        if (!consents.hasActiveConsent(worker.userId())) {
            throw new ConflictException("Worker has no active consent");
        }
        PracticalTest test = tests.save(new PracticalTest(request.workerProfileId(), request.taskId(), null,
                assessor.getId(), request.score(), conductedAt, request.notes(), now));
        audit.record(new AuditActor(assessor.getId(), assessor.getRole().name()), "PRACTICAL_TEST_RECORDED",
                "practical_test", String.valueOf(test.getId()),
                Map.of("workerProfileId", test.getWorkerProfileId(), "taskId", test.getTaskId()));
        return toDto(test);
    }

    /**
     * Oldest test first. The admin sees every assessor's tests; anyone else only
     * their own, so that one assessor's marks can't anchor the next one's.
     */
    @Transactional(readOnly = true)
    public List<PracticalTestDto> ofWorker(User viewer, Long workerProfileId) {
        List<PracticalTest> found = viewer.getRole() == User.Role.ADMIN
                ? tests.findByWorkerProfileIdOrderByConductedAtAscIdAsc(workerProfileId)
                : tests.findByWorkerProfileIdAndAssessorUserIdOrderByConductedAtAscIdAsc(
                        workerProfileId, viewer.getId());
        return found.stream().map(PracticalTestService::toDto).toList();
    }

    private static PracticalTestDto toDto(PracticalTest t) {
        return new PracticalTestDto(t.getId(), t.getWorkerProfileId(), t.getTaskId(), t.getAssessorUserId(),
                t.getScore(), t.getConductedAt(), t.getNotes(), t.getCreatedAt());
    }
}
