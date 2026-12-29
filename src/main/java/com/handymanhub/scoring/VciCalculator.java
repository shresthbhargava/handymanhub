package com.handymanhub.scoring;

import com.handymanhub.assessment.Decision;
import com.handymanhub.assessment.RaterAssessment;
import com.handymanhub.catalogue.TaskInfo;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.function.ToDoubleFunction;

/** The VCI v2 formula (spec 4.5). Pure: the same inputs and time give the same result. */
public final class VciCalculator {

    public static final String FORMULA_VERSION = "vci-2";

    private static final double HALF_LIFE_DAYS = 365;
    private static final double K = 2;
    private static final double PRIOR = 0.5;
    private static final double MIN_N_EFF = 3;
    private static final double SAFETY_PASS = 0.5;
    private static final double LEVEL_2_FROM = 0.55;
    private static final double LEVEL_3_FROM = 0.70;
    private static final double LEVEL_4_FROM = 0.85;
    // Rounding in doubles must not decide a threshold: three equal weights can
    // give an nEff of 2.9999999999999996.
    private static final double EPSILON = 1e-9;

    private VciCalculator() {}

    /** Uncorrected: the same as with {@link BiasModel#EMPTY}. */
    public static TaskScore scoreTask(TaskInfo task, List<EvidenceInput> inputs, Instant now) {
        return scoreTask(task, inputs, now, BiasModel.EMPTY);
    }

    /**
     * Items that don't count are left out, not scored as zero. Terms keep the
     * order of inputs. Each rating is corrected by the model (spec 4.6); which
     * items count, and their weights, do not depend on it.
     */
    public static TaskScore scoreTask(TaskInfo task, List<EvidenceInput> inputs, Instant now, BiasModel model) {
        List<EvidenceTerm> terms = inputs.stream()
                .filter(input -> counts(input, now))
                .map(input -> term(input, task.difficulty(), now, model))
                .toList();
        double sum = 0;
        double squares = 0;
        for (EvidenceTerm term : terms) {
            sum += term.weight();
            squares += term.weight() * term.weight();
        }
        double nEff = squares == 0 ? 0 : sum * sum / squares;
        return new TaskScore(task.taskId(), task.code(), task.difficulty(), task.safetyCritical(),
                score(terms, EvidenceTerm::rating), nEff, terms.size(), atLeast(nEff, MIN_N_EFF), terms);
    }

    /**
     * The task's score from its terms' uncorrected ratings, as if there were no
     * bias model. Needs the admin-grade terms scoreTask returns, not ones passed
     * through {@link EvidenceTerm#withoutRawRating()}.
     */
    public static double rawScore(TaskScore score) {
        return score(score.terms(), term -> {
            if (term.rawRating() == null) {
                throw new IllegalStateException("rawScore needs each term's rawRating; evidence "
                        + term.evidenceId() + " has none (a worker-facing term?)");
            }
            return term.rawRating();
        });
    }

    private static double score(List<EvidenceTerm> terms, ToDoubleFunction<EvidenceTerm> rating) {
        double sum = 0;
        double weighted = 0;
        for (EvidenceTerm term : terms) {
            sum += term.weight();
            weighted += term.weight() * rating.applyAsDouble(term);
        }
        return (weighted + K * PRIOR) / (sum + K);
    }

    /** The level over one trade's tasks. */
    public static TradeLevel tradeLevel(List<TaskScore> tasks) {
        int difficulties = 0;
        double weighted = 0;
        boolean capped = false;
        for (TaskScore task : tasks) {
            if (task.levelShown()) {
                difficulties += task.difficulty();
                weighted += task.difficulty() * task.score();
            }
            capped |= task.safetyCritical() && task.countedEvidence() > 0 && !atLeast(task.score(), SAFETY_PASS);
        }
        Double tradeScore = difficulties == 0 ? null : weighted / difficulties;
        Level level = capped ? Level.SUPERVISED_ONLY
                : tradeScore == null ? Level.NOT_ENOUGH_EVIDENCE
                : band(tradeScore);
        return new TradeLevel(tradeScore, level, capped);
    }

    private static Level band(double score) {
        if (atLeast(score, LEVEL_4_FROM)) {
            return Level.LEVEL_4;
        }
        if (atLeast(score, LEVEL_3_FROM)) {
            return Level.LEVEL_3;
        }
        return atLeast(score, LEVEL_2_FROM) ? Level.LEVEL_2 : Level.SUPERVISED_ONLY;
    }

    private static boolean atLeast(double value, double threshold) {
        return value >= threshold - EPSILON;
    }

    // Settled, approved by someone, and nobody rejected it or asked for more.
    private static boolean counts(EvidenceInput input, Instant now) {
        List<RaterAssessment> raters = input.ratings().latestPerRater();
        return !raters.isEmpty()
                && raters.stream().allMatch(r -> r.decision() == Decision.APPROVED)
                && input.ratings().isSettled(input.submittedAt(), now);
    }

    private static EvidenceTerm term(EvidenceInput input, int difficulty, Instant now, BiasModel model) {
        List<RaterAssessment> raters = input.ratings().latestPerRater();
        double ageDays = Duration.between(input.submittedAt(), now).toNanos() / (double) Duration.ofDays(1).toNanos();
        double recency = Math.pow(0.5, ageDays / HALF_LIFE_DAYS);
        double raw = (raters.stream().mapToInt(RaterAssessment::rating).average().orElseThrow() - 1) / 4;
        // Uncorrected ratings are whole numbers, so with a zero correction this
        // mean is bit for bit the raw one.
        double rating = (raters.stream()
                .mapToDouble(r -> model.corrected(r.mentorProfileId(), r.rating()).doubleValue())
                .average().orElseThrow() - 1) / 4;
        double confidence = raters.stream().mapToInt(RaterAssessment::confidence).average().orElseThrow() / 5;
        return new EvidenceTerm(input.evidenceId(), ageDays, recency, confidence,
                difficulty * recency * confidence, rating, raw);
    }
}
