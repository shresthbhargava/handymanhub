package com.handymanhub.pilot.service;

import com.handymanhub.audit.AuditActor;
import com.handymanhub.audit.AuditService;
import com.handymanhub.catalogue.TaskInfo;
import com.handymanhub.catalogue.TradeCatalogue;
import com.handymanhub.catalogue.TradeInfo;
import com.handymanhub.identity.User;
import com.handymanhub.pilot.dto.PracticalTestListDto;
import com.handymanhub.pilot.dto.PracticalTestListFreezeDto;
import com.handymanhub.pilot.dto.PracticalTestListRequestDto;
import com.handymanhub.pilot.dto.PracticalTestListTasksDto;
import com.handymanhub.pilot.model.PracticalTestList;
import com.handymanhub.pilot.repository.PracticalTestListRepository;
import com.handymanhub.pilot.repository.PracticalTestRepository;
import com.handymanhub.shared.ConflictException;
import com.handymanhub.shared.ResourceNotFoundException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The practical-test lists (analysis/README.md, "Practical-test task selection"):
 * the tasks every worker in a trade is tested on, one version per cohort. A
 * trade has at most one draft; a frozen list never changes; the current list is
 * the highest frozen version, and only it can be tested against.
 */
@Service
public class PracticalTestListService {

    private final PracticalTestListRepository lists;
    private final PracticalTestRepository tests;
    private final TradeCatalogue catalogue;
    private final AuditService audit;
    private final Clock clock;

    public PracticalTestListService(PracticalTestListRepository lists, PracticalTestRepository tests,
                                    TradeCatalogue catalogue, AuditService audit, Clock clock) {
        this.lists = lists;
        this.tests = tests;
        this.catalogue = catalogue;
        this.audit = audit;
        this.clock = clock;
    }

    /** A new draft, version max + 1. A second draft of the trade is a 409. */
    @Transactional
    public PracticalTestListDto create(User admin, PracticalTestListRequestDto request) {
        TradeInfo trade = catalogue.findTrade(request.tradeId())
                .orElseThrow(() -> new IllegalArgumentException("Unknown trade"));
        Set<Long> taskIds = checkedTasks(trade.tradeId(),
                request.taskIds() == null ? List.of() : request.taskIds());
        // The version is read before the draft check, not after: a draft another
        // request commits in between is then either seen by the check, or has this
        // same version and fails the unique key. Read the other way round, the check
        // could miss it and the max then count it, making a second draft.
        int version = lists.maxVersion(trade.tradeId()).orElse(0) + 1;
        lists.findFirstByTradeIdAndFrozenAtIsNull(trade.tradeId()).ifPresent(draft -> {
            throw draftExists(trade, draft.getVersion());
        });
        PracticalTestList list = new PracticalTestList(trade.tradeId(), version,
                clock.instant().truncatedTo(ChronoUnit.MICROS), admin.getId());
        list.replaceTasks(taskIds);
        try {
            list = lists.saveAndFlush(list);
        } catch (DataIntegrityViolationException e) {
            // Another request made the draft between the check and the insert: the
            // unique (trade, version) is what fails here. Anything else is not that.
            if (isDuplicateVersion(e)) {
                throw draftExists(trade, version);
            }
            throw e;
        }
        return toDto(list);
    }

    /** Replaces a draft's tasks; a frozen list is a 409. */
    @Transactional
    public PracticalTestListDto replaceTasks(User admin, Long listId, PracticalTestListTasksDto request) {
        PracticalTestList list = lists.findForUpdate(listId)
                .orElseThrow(() -> new ResourceNotFoundException("Practical test list not found"));
        if (list.isFrozen()) {
            throw new ConflictException("Practical test list version " + list.getVersion()
                    + " is frozen and cannot change: make a new version");
        }
        list.replaceTasks(checkedTasks(list.getTradeId(), request.taskIds()));
        return toDto(lists.saveAndFlush(list));
    }

    /**
     * Freezes a draft. An empty list, or one with a task of another trade, is a
     * 409. A missing safety-critical task of the trade is a warning, in the
     * response and the audit row, not a refusal. Freezing over tests already
     * recorded under the current list ends that cohort, so it needs confirm and
     * a reason.
     */
    // READ_COMMITTED, so that the count of tests under the current list sees
    // every test committed before its row lock was granted.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PracticalTestListDto freeze(User admin, Long listId, PracticalTestListFreezeDto request) {
        PracticalTestList list = lists.findForUpdate(listId)
                .orElseThrow(() -> new ResourceNotFoundException("Practical test list not found"));
        if (list.isFrozen()) {
            throw new ConflictException("Practical test list version " + list.getVersion() + " is already frozen");
        }
        if (list.getTaskIds().isEmpty()) {
            throw new ConflictException("An empty practical test list cannot be frozen");
        }
        TradeInfo trade = catalogue.findTrade(list.getTradeId()).orElseThrow();
        Map<Long, TaskInfo> ofTrade = tasksOf(trade.tradeId());
        if (!ofTrade.keySet().containsAll(list.getTaskIds())) {
            throw new ConflictException("The list has a task that is not in trade " + trade.code());
        }

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("tradeCode", trade.code());
        details.put("version", list.getVersion());
        details.put("taskCodes", codes(list.getTaskIds(), ofTrade));
        details.put("taskCodesSha256", sha256(codes(list.getTaskIds(), ofTrade)));
        details.put("missingSafetyCritical", missingSafetyCritical(list, ofTrade));

        String reason = request == null || request.reason() == null ? "" : request.reason().trim();
        if (!reason.isEmpty()) {
            details.put("reason", reason);
        }

        // Locks the current list, so that no test lands under it while this one
        // takes over (recording holds it shared).
        var previous = lists.findFirstByTradeIdAndFrozenAtIsNotNullOrderByVersionDesc(trade.tradeId())
                .flatMap(current -> lists.findForUpdate(current.getId()));
        if (previous.isPresent()) {
            long under = tests.countByListId(previous.get().getId());
            details.put("previousVersion", previous.get().getVersion());
            details.put("testsUnderPrevious", under);
            if (under > 0) {
                if (request == null || !Boolean.TRUE.equals(request.confirm()) || reason.isEmpty()) {
                    throw new ConflictException(under + " practical tests are recorded under version "
                            + previous.get().getVersion() + ": freezing version " + list.getVersion()
                            + " ends that cohort. Send confirm=true and a reason");
                }
            }
        }

        list.freeze(clock.instant().truncatedTo(ChronoUnit.MICROS), admin.getId());
        list = lists.saveAndFlush(list);
        audit.record(new AuditActor(admin.getId(), admin.getRole().name()), "PRACTICAL_TEST_LIST_FROZEN",
                "practical_test_list", String.valueOf(list.getId()), details);
        return toDto(list);
    }

    /** Every version of the trade's list, newest first. */
    @Transactional(readOnly = true)
    public List<PracticalTestListDto> ofTrade(Long tradeId) {
        return toDtos(lists.findByTradeIdOrderByVersionDesc(tradeId));
    }

    /** Each trade's current list, by trade code. */
    @Transactional(readOnly = true)
    public List<PracticalTestListDto> current() {
        return toDtos(lists.findCurrent()).stream()
                .sorted(Comparator.comparing(PracticalTestListDto::tradeCode)).toList();
    }

    // ---- helpers ----

    /** Whether the insert failed on the unique (trade, version): H2 and MySQL both name the key. */
    public static boolean isDuplicateVersion(DataIntegrityViolationException e) {
        return String.valueOf(e.getMostSpecificCause().getMessage()).toLowerCase(Locale.ROOT)
                .contains("uq_practical_test_lists_trade_version");
    }

    private Set<Long> checkedTasks(Long tradeId, Collection<Long> taskIds) {
        Set<Long> unique = new LinkedHashSet<>(taskIds);
        for (Long taskId : unique) {
            TaskInfo task = catalogue.findTask(taskId)
                    .orElseThrow(() -> new IllegalArgumentException("Unknown task " + taskId));
            if (!task.tradeId().equals(tradeId)) {
                throw new IllegalArgumentException("Task " + task.code() + " is not in the list's trade");
            }
        }
        return unique;
    }

    private static ConflictException draftExists(TradeInfo trade, int version) {
        return new ConflictException("Trade " + trade.code() + " already has a draft practical test list (version "
                + version + "): edit or freeze it");
    }

    private Map<Long, TaskInfo> tasksOf(Long tradeId) {
        Map<Long, TaskInfo> tasks = new LinkedHashMap<>();
        catalogue.tasksOf(tradeId).forEach(task -> tasks.put(task.taskId(), task));
        return tasks;
    }

    private static List<String> codes(Set<Long> taskIds, Map<Long, TaskInfo> ofTrade) {
        return taskIds.stream().map(id -> ofTrade.get(id).code()).sorted().toList();
    }

    private static List<String> missingSafetyCritical(PracticalTestList list, Map<Long, TaskInfo> ofTrade) {
        return ofTrade.values().stream()
                .filter(task -> task.safetyCritical() && !list.getTaskIds().contains(task.taskId()))
                .map(TaskInfo::code).sorted().toList();
    }

    /** The codes sorted, one per line, UTF-8. */
    static String sha256(List<String> sortedCodes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(String.join("\n", sortedCodes).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private PracticalTestListDto toDto(PracticalTestList list) {
        return toDtos(List.of(list)).get(0);
    }

    private List<PracticalTestListDto> toDtos(List<PracticalTestList> found) {
        if (found.isEmpty()) {
            return List.of();
        }
        Map<Long, Long> counts = new HashMap<>();
        tests.countByListIds(found.stream().map(PracticalTestList::getId).toList())
                .forEach(row -> counts.put((Long) row[0], ((Number) row[1]).longValue()));
        Map<Long, Long> currentIds = new HashMap<>();
        Map<Long, TradeInfo> trades = new HashMap<>();
        Map<Long, Map<Long, TaskInfo>> tasks = new HashMap<>();
        return found.stream().map(list -> {
            Long tradeId = list.getTradeId();
            TradeInfo trade = trades.computeIfAbsent(tradeId, id -> catalogue.findTrade(id).orElseThrow());
            Map<Long, TaskInfo> ofTrade = tasks.computeIfAbsent(tradeId, this::tasksOf);
            Long currentId = currentIds.computeIfAbsent(tradeId, id -> lists
                    .findFirstByTradeIdAndFrozenAtIsNotNullOrderByVersionDesc(id)
                    .map(PracticalTestList::getId).orElse(-1L));
            List<TaskInfo> listed = list.getTaskIds().stream()
                    // A task the catalogue moved to another trade still shows, by its own record.
                    .map(id -> ofTrade.containsKey(id) ? ofTrade.get(id) : catalogue.findTask(id).orElseThrow())
                    .sorted(Comparator.comparingInt(TaskInfo::difficulty).thenComparing(TaskInfo::code))
                    .toList();
            return new PracticalTestListDto(list.getId(), tradeId, trade.code(), list.getVersion(),
                    list.getCreatedAt(), list.getCreatedBy(), list.getFrozenAt(), list.getFrozenBy(),
                    Objects.equals(currentId, list.getId()), counts.getOrDefault(list.getId(), 0L),
                    sha256(listed.stream().map(TaskInfo::code).sorted().toList()),
                    missingSafetyCritical(list, ofTrade),
                    listed.stream().map(task -> new PracticalTestListDto.Task(task.taskId(), task.code(),
                            task.nameEn(), task.nameHi(), task.difficulty(), task.safetyCritical())).toList());
        }).collect(Collectors.toList());
    }
}
