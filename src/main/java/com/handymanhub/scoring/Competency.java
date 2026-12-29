package com.handymanhub.scoring;

import com.handymanhub.assessment.AssessmentQueries;
import com.handymanhub.assessment.EvidenceRatings;
import com.handymanhub.catalogue.TaskInfo;
import com.handymanhub.catalogue.TradeCatalogue;
import com.handymanhub.catalogue.TradeInfo;
import com.handymanhub.evidence.EvidenceQueries;
import com.handymanhub.evidence.SubmittedEvidence;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Workers' competency, computed afresh from their evidence. Callers decide who
 * may see it. The task scores' terms carry admin-grade rawRating; worker-facing
 * callers must use {@link EvidenceTerm#withoutRawRating()} (as SkillCardService does).
 */
@Service
@Transactional(readOnly = true)
public class Competency {

    private final EvidenceQueries evidence;
    private final AssessmentQueries assessments;
    private final TradeCatalogue catalogue;
    private final BiasModelService biasModels;
    private final Clock clock;

    public Competency(EvidenceQueries evidence, AssessmentQueries assessments, TradeCatalogue catalogue,
                      BiasModelService biasModels, Clock clock) {
        this.evidence = evidence;
        this.assessments = assessments;
        this.catalogue = catalogue;
        this.biasModels = biasModels;
        this.clock = clock;
    }

    /** With the current bias model. */
    public List<TradeCompetency> forWorker(Long workerProfileId) {
        return forWorker(workerProfileId, biasModels.current());
    }

    /**
     * One entry per trade with submitted evidence, by trade code; tasks by task
     * code. Ratings are corrected by {@code model}, which the caller loads once.
     */
    public List<TradeCompetency> forWorker(Long workerProfileId, BiasModel model) {
        Instant now = clock.instant();
        List<SubmittedEvidence> items = evidence.submittedEvidenceOf(workerProfileId);
        Map<UUID, EvidenceRatings> ratings =
                assessments.ratingsFor(items.stream().map(SubmittedEvidence::id).toList());
        Map<Long, List<EvidenceInput>> byTask = items.stream().collect(Collectors.groupingBy(
                SubmittedEvidence::taskId,
                Collectors.mapping(i -> new EvidenceInput(i.id(), i.submittedAt(), ratings.get(i.id())),
                        Collectors.toList())));
        // A task or trade that evidence points to exists: the database has the foreign keys.
        Map<Long, List<TaskScore>> byTrade = byTask.entrySet().stream()
                .map(entry -> {
                    TaskInfo task = catalogue.findTask(entry.getKey()).orElseThrow();
                    return Map.entry(task.tradeId(), VciCalculator.scoreTask(task, entry.getValue(), now, model));
                })
                .collect(Collectors.groupingBy(Map.Entry::getKey,
                        Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
        return byTrade.entrySet().stream()
                .map(entry -> toTrade(catalogue.findTrade(entry.getKey()).orElseThrow(), entry.getValue()))
                .sorted(Comparator.comparing(TradeCompetency::tradeCode))
                .toList();
    }

    private static TradeCompetency toTrade(TradeInfo trade, List<TaskScore> tasks) {
        List<TaskScore> sorted = tasks.stream().sorted(Comparator.comparing(TaskScore::code)).toList();
        return new TradeCompetency(trade.tradeId(), trade.code(), trade.nameEn(), trade.nameHi(),
                VciCalculator.tradeLevel(sorted), sorted.stream().mapToInt(TaskScore::countedEvidence).sum(), sorted);
    }
}
