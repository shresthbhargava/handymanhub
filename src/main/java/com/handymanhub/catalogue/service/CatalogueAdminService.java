package com.handymanhub.catalogue.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.audit.AuditActor;
import com.handymanhub.audit.AuditService;
import com.handymanhub.catalogue.dto.TaskRequestDto;
import com.handymanhub.catalogue.dto.TaskResponseDto;
import com.handymanhub.catalogue.dto.TradeRequestDto;
import com.handymanhub.catalogue.dto.TradeResponseDto;
import com.handymanhub.catalogue.model.Task;
import com.handymanhub.catalogue.model.Trade;
import com.handymanhub.catalogue.repository.TaskRepository;
import com.handymanhub.catalogue.repository.TradeRepository;
import com.handymanhub.shared.ConflictException;
import com.handymanhub.shared.ResourceNotFoundException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Writes to the catalogue. Scores are recomputed from it, not stored, so a change
 * to a task's difficulty or safety flag re-weights every score computed afterwards;
 * each write is audited.
 */
@Service
@Transactional
public class CatalogueAdminService {

    // MySQL TEXT holds this many bytes.
    private static final int MAX_RUBRIC_BYTES = 65_535;

    private final TradeRepository tradeRepository;
    private final TaskRepository taskRepository;
    private final AuditService auditService;
    private final ObjectMapper json;

    public CatalogueAdminService(TradeRepository tradeRepository, TaskRepository taskRepository,
                                 AuditService auditService, ObjectMapper json) {
        this.tradeRepository = tradeRepository;
        this.taskRepository = taskRepository;
        this.auditService = auditService;
        this.json = json;
    }

    public TradeResponseDto createTrade(AuditActor actor, TradeRequestDto request) {
        // The code, or either name, may match one already there however it is spelled.
        for (Trade existing : tradeRepository.findAllForUpdate()) {
            if (existing.getCode().equalsIgnoreCase(request.code())) {
                throw new TradeExistsException("Trade code already exists", toDto(existing));
            }
            if (sameName(existing.getNameEn(), request.nameEn()) || sameName(existing.getNameHi(), request.nameHi())) {
                throw new TradeExistsException("Trade name already exists", toDto(existing));
            }
        }
        Trade trade = new Trade();
        trade.setCode(request.code());
        trade.setNameEn(request.nameEn());
        trade.setNameHi(request.nameHi());
        try {
            trade = tradeRepository.saveAndFlush(trade);
        } catch (DataIntegrityViolationException e) {
            // Another request took the code between the check and the insert. The
            // request is validated, so the unique code is what can fail here.
            throw tradeCodeTaken();
        }
        auditService.record(actor, "TRADE_CREATED", "trade", String.valueOf(trade.getId()),
                Map.of("code", trade.getCode()));
        return toDto(trade);
    }

    /** Alike once tidied: NFC, no outer spaces, single inner ones, any case. */
    static boolean sameName(String a, String b) {
        return nameKey(a).equals(nameKey(b));
    }

    private static String nameKey(String name) {
        return Normalizer.normalize(name, Normalizer.Form.NFC).strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static TradeResponseDto toDto(Trade t) {
        return new TradeResponseDto(t.getId(), t.getCode(), t.getNameEn(), t.getNameHi());
    }

    public TaskResponseDto createTask(AuditActor actor, String tradeCode, TaskRequestDto request) {
        if (request.code() == null) {
            throw new IllegalArgumentException("code is required");
        }
        checkRubric(request.rubricJson());
        Trade trade = tradeRepository.findByCode(tradeCode)
                .orElseThrow(() -> new ResourceNotFoundException("Trade not found: " + tradeCode));
        if (taskRepository.findByCode(request.code()).isPresent()) {
            throw taskCodeTaken();
        }
        Task task = new Task();
        task.setTradeId(trade.getId());
        task.setCode(request.code());
        apply(request, task);
        try {
            task = taskRepository.saveAndFlush(task);
        } catch (DataIntegrityViolationException e) {
            // As in createTrade.
            throw taskCodeTaken();
        }
        auditService.record(actor, "TASK_CREATED", "task", String.valueOf(task.getId()),
                Map.of("code", task.getCode(),
                        "difficulty", task.getDifficulty(),
                        "safetyCritical", task.getSafetyCritical()));
        return toDto(task);
    }

    public TaskResponseDto updateTask(AuditActor actor, Long taskId, TaskRequestDto request) {
        checkRubric(request.rubricJson());
        // Locked, so that concurrent edits each audit the values they really replaced.
        Task task = taskRepository.findForUpdate(taskId)
                .orElseThrow(() -> new ResourceNotFoundException("Task", taskId));
        if (request.code() != null && !request.code().equals(task.getCode())) {
            throw new IllegalArgumentException("code cannot be changed");
        }
        int oldDifficulty = task.getDifficulty();
        boolean oldSafetyCritical = task.getSafetyCritical();
        String oldRubric = task.getRubricJson();
        apply(request, task);
        // A client that does not send the rubric must not wipe it; "[]" clears it.
        if (request.rubricJson() == null) {
            task.setRubricJson(oldRubric);
        }
        boolean rubricChanged = !Objects.equals(oldRubric, task.getRubricJson());
        auditService.record(actor, "TASK_UPDATED", "task", String.valueOf(taskId),
                Map.of("oldDifficulty", oldDifficulty,
                        "newDifficulty", task.getDifficulty(),
                        "oldSafetyCritical", oldSafetyCritical,
                        "newSafetyCritical", task.getSafetyCritical(),
                        "rubricChanged", rubricChanged));
        return toDto(task);
    }

    private static void apply(TaskRequestDto request, Task task) {
        task.setNameEn(request.nameEn());
        task.setNameHi(request.nameHi());
        task.setDifficulty(request.difficulty());
        task.setSafetyCritical(request.safetyCritical());
        task.setNosCode(request.nosCode());
        task.setRubricJson(request.rubricJson());
    }

    private void checkRubric(String rubricJson) {
        if (rubricJson == null) {
            return;
        }
        if (rubricJson.getBytes(StandardCharsets.UTF_8).length > MAX_RUBRIC_BYTES) {
            throw new IllegalArgumentException("rubricJson is too large");
        }
        if (!isRubric(rubricJson)) {
            throw new IllegalArgumentException("rubricJson must be an array of {id, textEn, textHi}");
        }
    }

    private boolean isRubric(String rubricJson) {
        JsonNode items;
        try {
            items = json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(rubricJson);
        } catch (JsonProcessingException e) {
            return false;
        }
        if (!items.isArray()) {
            return false;
        }
        // Compared as text: an assessment's rubricScores are keyed by id, and JSON keys are strings.
        Set<String> ids = new HashSet<>();
        for (JsonNode item : items) {
            JsonNode id = item.path("id");
            boolean usableId = id.isIntegralNumber() || isText(id);
            if (!usableId || !isText(item.path("textEn")) || !isText(item.path("textHi"))
                    || !ids.add(id.asText())) {
                return false;
            }
        }
        return true;
    }

    private static boolean isText(JsonNode node) {
        return node.isTextual() && !node.asText().isBlank();
    }

    private static TaskResponseDto toDto(Task k) {
        return new TaskResponseDto(k.getId(), k.getCode(), k.getNameEn(), k.getNameHi(),
                k.getDifficulty(), k.getSafetyCritical(), k.getNosCode(), k.getRubricJson());
    }

    private static ConflictException tradeCodeTaken() {
        return new ConflictException("Trade code already exists");
    }

    private static ConflictException taskCodeTaken() {
        return new ConflictException("Task code already exists");
    }
}
