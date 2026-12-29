package com.handymanhub.pilot.service;

import com.handymanhub.assessment.AssessmentQueries;
import com.handymanhub.assessment.RecordedRating;
import com.handymanhub.audit.AuditActor;
import com.handymanhub.audit.AuditService;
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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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

    public PilotExportService(Pseudonymiser pseudonymiser, ProfileDirectory profiles, ConsentRegistry consents,
                              Competency competency, PracticalTests practicalTests, AssessmentQueries assessments,
                              EvidenceQueries evidence, TradeCatalogue catalogue, BiasModelService biasModels,
                              AuditService audit) {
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
    }

    /**
     * One row per worker and task on their skill card. task_score is corrected by
     * the current bias model, named in bias_model ("none" before the first run);
     * task_score_raw is the same score uncorrected. One model for the whole file.
     */
    @Transactional
    public String competencyCsv(User admin) {
        pseudonymiser.requireKey();
        Csv csv = new Csv("worker_pid", "trade_code", "task_code", "difficulty", "safety_critical",
                "task_score", "task_score_raw", "bias_model", "n_eff", "counted_evidence",
                "practical_test_score", "practical_test_date");
        BiasModel model = biasModels.current();
        Map<Long, String> workers = consentingWorkers();
        Map<Long, Map<Long, PracticalTestResult>> tests = practicalTests.latestFor(workers.keySet());
        workers.entrySet().stream().sorted(Map.Entry.comparingByValue()).forEach(worker -> {
            for (TradeCompetency trade : competency.forWorker(worker.getKey(), model)) {
                for (TaskScore task : trade.tasks()) {
                    PracticalTestResult test = tests.getOrDefault(worker.getKey(), Map.of()).get(task.taskId());
                    csv.row(worker.getValue(), trade.tradeCode(), task.code(), task.difficulty(),
                            task.safetyCritical(), task.score(), VciCalculator.rawScore(task), model.label(),
                            task.nEff(), task.countedEvidence(),
                            test == null ? null : test.score(), test == null ? null : test.conductedAt());
                }
            }
        });
        return downloaded(admin, "competency.csv", csv);
    }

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

    /** Worker profile id → pseudonym. */
    private Map<Long, String> consentingWorkers() {
        return profiles.allWorkerProfiles().stream()
                .filter(worker -> consents.hasActiveConsent(worker.userId()))
                .collect(Collectors.toMap(WorkerRef::workerProfileId,
                        worker -> pseudonymiser.of("worker", worker.workerProfileId())));
    }

    private String downloaded(User admin, String file, Csv csv) {
        audit.record(new AuditActor(admin.getId(), admin.getRole().name()), "EXPORT_DOWNLOADED",
                "pilot_export", file, Map.of("rows", csv.rows()));
        return csv.toString();
    }
}
