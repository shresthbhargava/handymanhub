package com.handymanhub.pilot.service;

import com.handymanhub.audit.AuditActor;
import com.handymanhub.audit.AuditService;
import com.handymanhub.catalogue.TradeCatalogue;
import com.handymanhub.identity.ProfileDirectory;
import com.handymanhub.identity.User;
import com.handymanhub.pilot.dto.PracticalTestDto;
import com.handymanhub.pilot.dto.PracticalTestRequestDto;
import com.handymanhub.pilot.model.PracticalTest;
import com.handymanhub.pilot.repository.PracticalTestRepository;
import org.springframework.stereotype.Service;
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
    private final AuditService audit;
    private final Clock clock;

    public PracticalTestService(PracticalTestRepository tests, ProfileDirectory profiles,
                                TradeCatalogue catalogue, AuditService audit, Clock clock) {
        this.tests = tests;
        this.profiles = profiles;
        this.catalogue = catalogue;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public PracticalTestDto record(User assessor, PracticalTestRequestDto request) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        // The columns hold microseconds.
        Instant conductedAt = request.conductedAt().truncatedTo(ChronoUnit.MICROS);
        if (conductedAt.isAfter(now)) {
            throw new IllegalArgumentException("conductedAt cannot be in the future");
        }
        if (profiles.workerByProfileId(request.workerProfileId()).isEmpty()) {
            throw new IllegalArgumentException("Unknown worker");
        }
        if (catalogue.findTask(request.taskId()).isEmpty()) {
            throw new IllegalArgumentException("Unknown task");
        }
        PracticalTest test = tests.save(new PracticalTest(request.workerProfileId(), request.taskId(),
                assessor.getId(), request.score(), conductedAt, request.notes(), now));
        audit.record(new AuditActor(assessor.getId(), assessor.getRole().name()), "PRACTICAL_TEST_RECORDED",
                "practical_test", String.valueOf(test.getId()),
                Map.of("workerProfileId", test.getWorkerProfileId(), "taskId", test.getTaskId()));
        return toDto(test);
    }

    /** Oldest test first. */
    @Transactional(readOnly = true)
    public List<PracticalTestDto> ofWorker(Long workerProfileId) {
        return tests.findByWorkerProfileIdOrderByConductedAtAscIdAsc(workerProfileId).stream()
                .map(PracticalTestService::toDto)
                .toList();
    }

    private static PracticalTestDto toDto(PracticalTest t) {
        return new PracticalTestDto(t.getId(), t.getWorkerProfileId(), t.getTaskId(), t.getAssessorUserId(),
                t.getScore(), t.getConductedAt(), t.getNotes(), t.getCreatedAt());
    }
}
