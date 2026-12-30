package com.handymanhub.pilot.service;

import com.handymanhub.assessment.AssessmentQueries;
import com.handymanhub.assessment.RecordedRating;
import com.handymanhub.audit.AuditActor;
import com.handymanhub.audit.AuditService;
import com.handymanhub.catalogue.TaskInfo;
import com.handymanhub.catalogue.TradeCatalogue;
import com.handymanhub.evidence.EvidenceQueries;
import com.handymanhub.evidence.EvidenceSummary;
import com.handymanhub.identity.ConsentRegistry;
import com.handymanhub.identity.ProfileDirectory;
import com.handymanhub.identity.User;
import com.handymanhub.identity.WorkerRef;
import com.handymanhub.pilot.PracticalTestResult;
import com.handymanhub.pilot.PracticalTests;
import com.handymanhub.scoring.BiasModel;
import com.handymanhub.scoring.BiasModelService;
import com.handymanhub.scoring.Competency;
import com.handymanhub.scoring.TaskScore;
import com.handymanhub.scoring.TradeCompetency;
import com.handymanhub.scoring.VciCalculator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The pilot's research data. Only workers with active consent are in it, known
 * by pseudonym; no free text, object keys or raw ids are written. Rows are
 * ordered by pseudonym, so that their order says nothing about the ids.
 */
@Service
public class PilotExportService {

    private final Pseudonymiser pseudonymiser;
    private final ProfileDirectory profiles;
    private final ConsentRegistry consents;
    private final Competency competency;
    private final PracticalTests practicalTests;
    private final AssessmentQueries assessments;
    private final EvidenceQueries evidence;
    private final TradeCatalogue catalogue;
    private final BiasModelService biasModels;
    private final AuditService audit;
    private final Clock clock;

    public PilotExportService(Pseudonymiser pseudonymiser, ProfileDirectory profiles, ConsentRegistry consents,
                              Competency competency, PracticalTests practicalTests, AssessmentQueries assessments,
                              EvidenceQueries evidence, TradeCatalogue catalogue, BiasModelService biasModels,
                              AuditService audit, Clock clock) {
        this.pseudonymiser = pseudonymiser;
        this.profiles = profiles;
        this.consents = consents;
        this.competency = competency;
        this.practicalTests = practicalTests;
        this.assessments = assessments;
        this.evidence = evidence;
        this.catalogue = catalogue;
        this.biasModels = biasModels;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * One row per worker and task on their skill card. task_score is corrected by
     * the current bias model, named in bias_model ("none" before the first run);
     * task_score_raw is the same score uncorrected. One model for the whole file.
     * <p>
     * A tested task with no submitted evidence has a row too: its task_score,
     * task_score_raw, bias_model and n_eff are empty and counted_evidence is 0.
     * Each worker's rows are in trade code, then task code, order.
     * practical_test_list_version is the version of the list the test was
     * recorded under, from the tested row's own list.
     */
    @Transactional
    public String competencyCsv(User admin) {
        pseudonymiser.requireKey();
        Csv csv = new Csv("worker_pid", "trade_code", "task_code", "difficulty", "safety_critical",
                "task_score", "task_score_raw", "bias_model", "n_eff", "counted_evidence",
                "practical_test_score", "practical_test_date", "practical_test_list_version");
        BiasModel model = biasModels.current();
        Map<Long, String> workers = consentingWorkers();
        Map<Long, Map<Long, PracticalTestResult>> tests = practicalTests.latestFor(workers.keySet());
        Map<Long, String> tradeCodes = new HashMap<>();
        workers.entrySet().stream().sorted(Map.Entry.comparingByValue()).forEach(worker -> {
            Map<Long, PracticalTestResult> tested = tests.getOrDefault(worker.getKey(), Map.of());
            List<CompetencyRow> rows = new ArrayList<>();
            Set<Long> withEvidence = new HashSet<>();
            for (TradeCompetency trade : competency.forWorker(worker.getKey(), model)) {
                for (TaskScore task : trade.tasks()) {
                    withEvidence.add(task.taskId());
                    rows.add(new CompetencyRow(trade.tradeCode(), task.code(), task.difficulty(),
                            task.safetyCritical(), task.score(), VciCalculator.rawScore(task), model.label(),
                            task.nEff(), task.countedEvidence(), tested.get(task.taskId())));
                }
            }
            tested.forEach((taskId, test) -> {
                if (!withEvidence.contains(taskId)) {
                    // A tested task exists: practical_tests has the foreign key.
                    TaskInfo task = catalogue.findTask(taskId).orElseThrow();
                    String tradeCode = tradeCodes.computeIfAbsent(task.tradeId(),
                            id -> catalogue.findTrade(id).orElseThrow().code());
                    rows.add(new CompetencyRow(tradeCode, task.code(), task.difficulty(), task.safetyCritical(),
                            null, null, null, null, 0, test));
                }
            });
            rows.sort(Comparator.comparing(CompetencyRow::tradeCode).thenComparing(CompetencyRow::taskCode));
            for (CompetencyRow row : rows) {
                csv.row(worker.getValue(), row.tradeCode(), row.taskCode(), row.difficulty(), row.safetyCritical(),
                        row.score(), row.rawScore(), row.biasModel(), row.nEff(), row.countedEvidence(),
                        row.test() == null ? null : row.test().score(),
                        row.test() == null ? null : row.test().conductedAt(),
                        row.test() == null ? null : row.test().listVersion());
            }
        });
        return downloaded(admin, "competency.csv", csv);
    }

    /** A row of competency.csv; the scores, bias_model and n_eff are null for a task without evidence. */
    private record CompetencyRow(String tradeCode, String taskCode, int difficulty, boolean safetyCritical,
                                 Double score, Double rawScore, String biasModel, Double nEff,
                                 int countedEvidence, PracticalTestResult test) {}

    /** One row per assessment, superseded ones too, of submitted evidence. */
    @Transactional
    public String ratingsCsv(User admin) {
        pseudonymiser.requireKey();
        Csv csv = new Csv("evidence_pid", "worker_pid", "task_code", "capture_mode", "mentor_pid",
                "assignment_reason", "decision", "rating", "confidence", "assessed_at", "superseded");
        Map<Long, String> workers = consentingWorkers();
        Map<UUID, Optional<EvidenceSummary>> items = new HashMap<>();
        Map<Long, String> taskCodes = new HashMap<>();
        List<Object[]> rows = new ArrayList<>();
        for (RecordedRating rating : assessments.allRatings()) {
            EvidenceSummary item = items.computeIfAbsent(rating.evidenceId(), evidence::summary)
                    .filter(e -> e.status().equals("SUBMITTED") && workers.containsKey(e.workerProfileId()))
                    .orElse(null);
            if (item == null) {
                continue;
            }
            rows.add(new Object[] {
                    pseudonymiser.of("evidence", item.id()),
                    workers.get(item.workerProfileId()),
                    taskCodes.computeIfAbsent(item.taskId(), id -> catalogue.findTask(id).orElseThrow().code()),
                    item.captureMode(),
                    pseudonymiser.of("mentor", rating.mentorProfileId()),
                    rating.assignmentReason(),
                    rating.decision(),
                    rating.rating(),
                    rating.confidence(),
                    rating.at(),
                    rating.superseded()});
        }
        // A stable sort: each item's ratings stay oldest first.
        rows.sort(Comparator.comparing(row -> (String) row[0]));
        rows.forEach(csv::row);
        return downloaded(admin, "ratings.csv", csv);
    }

    /**
     * The current bias model run, one row per mentor in it, by pseudonym. mentor_pid
     * is the pseudonym ratings.csv uses. A run with no mentors is one row with the
     * mentor cells empty; before the first run the file is its header alone.
     * competency.csv names its run in bias_model as "{method} run {run_id}", so the
     * analysis can check that the two files carry the same run.
     */
    @Transactional
    public String biasModelCsv(User admin) {
        pseudonymiser.requireKey();
        Csv csv = new Csv("run_id", "method", "computed_at", "items_used", "mentor_pid", "n", "leniency", "shrunk");
        BiasModel model = biasModels.current();
        if (model.runId() != null) {
            if (model.mentors().isEmpty()) {
                csv.row(model.runId(), model.version(), model.computedAt(), model.itemsUsed(), null, null, null, null);
            }
            model.mentors().stream()
                    .map(mentor -> new Object[] {model.runId(), model.version(), model.computedAt(),
                            model.itemsUsed(), pseudonymiser.of("mentor", mentor.mentorProfileId()),
                            mentor.coRatedItems(), mentor.leniency(), mentor.shrunk()})
                    .sorted(Comparator.comparing(row -> (String) row[4]))
                    .forEach(csv::row);
        }
        return downloaded(admin, "bias_model.csv", csv);
    }

    /** Worker profile id → pseudonym. */
    private Map<Long, String> consentingWorkers() {
        return profiles.allWorkerProfiles().stream()
                .filter(worker -> consents.hasActiveConsent(worker.userId()))
                .collect(Collectors.toMap(WorkerRef::workerProfileId,
                        worker -> pseudonymiser.of("worker", worker.workerProfileId())));
    }

    /**
     * Audits the download with the server's instant and the SHA-256 of the body as
     * sent (UTF-8), so the analysis file's logged hash can be matched to its row.
     */
    private String downloaded(User admin, String file, Csv csv) {
        String body = csv.toString();
        audit.record(new AuditActor(admin.getId(), admin.getRole().name()), "EXPORT_DOWNLOADED",
                "pilot_export", file, Map.of("rows", csv.rows(),
                        "exportedAt", clock.instant().truncatedTo(ChronoUnit.MICROS).toString(),
                        "sha256", sha256(body)));
        return body;
    }

    private static String sha256(String body) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(body.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java platform has SHA-256", e);
        }
    }
}
