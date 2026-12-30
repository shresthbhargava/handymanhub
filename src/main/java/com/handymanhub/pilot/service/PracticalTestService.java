package com.handymanhub.pilot.service;

import com.handymanhub.audit.AuditActor;
import com.handymanhub.audit.AuditService;
import com.handymanhub.catalogue.TaskInfo;
import com.handymanhub.catalogue.TradeCatalogue;
import com.handymanhub.identity.ConsentRegistry;
import com.handymanhub.identity.ProfileDirectory;
import com.handymanhub.identity.User;
import com.handymanhub.identity.WorkerRef;
import com.handymanhub.pilot.dto.PracticalTestDto;
import com.handymanhub.pilot.dto.PracticalTestRequestDto;
import com.handymanhub.pilot.model.PracticalTest;
import com.handymanhub.pilot.model.PracticalTestList;
import com.handymanhub.pilot.repository.PracticalTestListRepository;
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
    private final PracticalTestListRepository lists;
    private final ProfileDirectory profiles;
    private final TradeCatalogue catalogue;
    private final ConsentRegistry consents;
    private final AuditService audit;
    private final Clock clock;

    public PracticalTestService(PracticalTestRepository tests, PracticalTestListRepository lists,
                                ProfileDirectory profiles, TradeCatalogue catalogue, ConsentRegistry consents,
                                AuditService audit, Clock clock) {
        this.tests = tests;
        this.lists = lists;
        this.profiles = profiles;
        this.catalogue = catalogue;
        this.consents = consents;
        this.audit = audit;
        this.clock = clock;
    }

    // The worker's row is locked before the consent check, so that a result can't
    // land behind a withdrawal with its notes; READ_COMMITTED to see it. Then the
    // list's row, shared: freezing the trade's next version locks it for update,
    // so a test either lands before that freeze counts the tests under this list,
    // or waits and then finds the list is no longer current.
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
        TaskInfo task = catalogue.findTask(request.taskId())
                .orElseThrow(() -> new IllegalArgumentException("Unknown task"));
        if (!lists.existsById(request.listId())) {
            throw new IllegalArgumentException("Unknown practical test list");
        }
        consents.lockWorker(worker.userId());
        if (!consents.hasActiveConsent(worker.userId())) {
            throw new ConflictException("Worker has no active consent");
        }
        PracticalTestList list = lists.findForShare(request.listId()).orElseThrow();
        checkList(list, task, conductedAt);
        PracticalTest test = tests.save(new PracticalTest(request.workerProfileId(), request.taskId(), list.getId(),
                assessor.getId(), request.score(), conductedAt, request.notes(), now));
        audit.record(new AuditActor(assessor.getId(), assessor.getRole().name()), "PRACTICAL_TEST_RECORDED",
                "practical_test", String.valueOf(test.getId()),
                Map.of("workerProfileId", test.getWorkerProfileId(), "taskId", test.getTaskId()));
        return toDto(test);
    }

    // Each refusal says the form is out of date: the assessor's screen offers only
    // the current list's tasks, so a mismatch means it changed after loading.
    private void checkList(PracticalTestList list, TaskInfo task, Instant conductedAt) {
        if (!list.getTradeId().equals(task.tradeId())) {
            throw new ConflictException("Practical test list is for another trade: reload");
        }
        if (!list.isFrozen()) {
            throw new ConflictException("Practical test list is not frozen: a trade is tested only on a frozen list");
        }
        PracticalTestList current = lists.findFirstByTradeIdAndFrozenAtIsNotNullOrderByVersionDesc(task.tradeId())
                .orElseThrow();
        if (!current.getId().equals(list.getId())) {
            throw new ConflictException("Practical test list changed (version " + current.getVersion()
                    + " is current): reload");
        }
        if (!list.getTaskIds().contains(task.taskId())) {
            throw new ConflictException("Task is not on the practical test list: reload");
        }
        // To the minute: the assessor's form records no seconds.
        if (conductedAt.isBefore(list.getFrozenAt().truncatedTo(ChronoUnit.MINUTES))) {
            throw new ConflictException("conductedAt is before the practical test list was frozen");
        }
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
        return new PracticalTestDto(t.getId(), t.getWorkerProfileId(), t.getTaskId(), t.getListId(),
                t.getAssessorUserId(), t.getScore(), t.getConductedAt(), t.getNotes(), t.getCreatedAt());
    }
}
