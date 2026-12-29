package com.handymanhub.scoring;

import com.handymanhub.assessment.Decision;
import com.handymanhub.assessment.EvidenceRatings;
import com.handymanhub.assessment.RaterAssessment;
import com.handymanhub.catalogue.TaskInfo;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/*
 * Golden tests for bias-corrected scoring (spec 4.5 with 4.6). The expected
 * values are never to be regenerated from the implementation.
 */
class VciBiasCorrectionGoldenTest {

    private static final Instant NOW = Instant.parse("2026-12-24T00:00:00Z");
    private static final double TOLERANCE = 1e-9;

    /*
     * The expected doubles were printed by VciCalculator.scoreTask before bias
     * correction existed (commit 7b53f8d), for the inputs below, and are compared
     * exactly: with no correction, not one bit of any score may change.
     */
    @Test
    void emptyModelChangesNoScore() {
        TaskInfo task = new TaskInfo(1L, 1L, "T", "Task", "कार्य", 4, true, null);
        List<EvidenceInput> inputs = List.of(
                item(1, 0, approved(1, 5, 5), approved(2, 4, 3)),
                item(2, 1.5, approved(1, 3, 4)),
                item(3, 400, approved(2, 2, 2), approved(3, 5, 4), approved(1, 4, 5)),
                item(4, 30, approved(3, 1, 5)),
                item(5, 7, approved(1, 4, 3), approved(3, 4, 1)));
        BiasModel emptyRun = new BiasModel(7L, BiasModel.METHOD, NOW, 0, List.of());
        BiasModel otherMentors = new BiasModel(8L, BiasModel.METHOD, NOW, 3, List.of(
                new MentorLeniency(41L, new BigDecimal("1.2000"), 3, new BigDecimal("0.4500")),
                new MentorLeniency(1L, BigDecimal.ZERO.setScale(4), 3, BigDecimal.ZERO.setScale(4))));

        for (TaskScore score : List.of(
                VciCalculator.scoreTask(task, inputs, NOW),
                VciCalculator.scoreTask(task, inputs, NOW, BiasModel.EMPTY),
                VciCalculator.scoreTask(task, inputs, NOW, emptyRun),
                VciCalculator.scoreTask(task, inputs, NOW, otherMentors))) {
            assertEquals(0.4956483432648994, score.score());
            assertEquals(0.4956483432648994, VciCalculator.rawScore(score));
            assertEquals(4.4056421997656585, score.nEff());
            assertEquals(5, score.countedEvidence());
            assertTrue(score.levelShown());
            double[][] terms = {
                    // ageDays, recency, confidence, weight, rating
                    {0.0, 1.0, 0.8, 3.2, 0.875},
                    {1.5, 0.9971555032120581, 0.8, 3.1908976102785864, 0.5},
                    {400.0, 0.46784728587030916, 0.7333333333333333, 1.3723520385529067, 0.6666666666666666},
                    {30.0, 0.9446214619130648, 1.0, 3.7784858476522594, 0.0},
                    {7.0, 0.9867947312196229, 0.4, 1.5788715699513967, 0.75}};
            assertEquals(terms.length, score.terms().size());
            for (int i = 0; i < terms.length; i++) {
                EvidenceTerm term = score.terms().get(i);
                assertEquals(new UUID(0, i + 1), term.evidenceId());
                assertEquals(terms[i][0], term.ageDays());
                assertEquals(terms[i][1], term.recency());
                assertEquals(terms[i][2], term.confidence());
                assertEquals(terms[i][3], term.weight());
                assertEquals(terms[i][4], term.rating());
                assertEquals(terms[i][4], term.rawRating());
            }
            TradeLevel trade = VciCalculator.tradeLevel(List.of(score));
            assertEquals(0.4956483432648994, trade.tradeScore());
            assertEquals(Level.SUPERVISED_ONLY, trade.level());
            assertTrue(trade.safetyCapped());
        }
    }

    /*
     * Model: m1 shrunk = +0.6 (lenient), m2 shrunk = -0.4 (harsh), m3 not in the model (0).
     * Task: difficulty 3, not safety-critical. corrected = clamp(r - shrunk, 1, 5), per rater,
     * before the raters' mean.
     *
     * item age raters (r, c)        corrected             mean  rating        raw rating      conf  weight
     *  1    0  m1 (5,5), m2 (4,3)   5-0.6=4.4, 4+0.4=4.4    4.4  3.4/4 = 0.85  (4.5-1)/4=0.875  0.8   3*1*0.8 = 2.4
     *  2  365  m1 (5,5)             4.4                     4.4  0.85          1                1.0   3*0.5*1 = 1.5
     *  3    0  m2 (5,4)             5.4 → clamped to 5      5    1             1                0.8   2.4
     *  4    0  m1 (1,4)             0.4 → clamped to 1      1    0             0                0.8   2.4
     *  5    0  m3 (4,4)             4 (not in the model)    4    0.75          0.75             0.8   2.4
     *  6    0  m1 (5,4), m2 (5,4)   4.4, 5.4 → clamped 5    4.7  3.7/4 = 0.925 1                0.8   2.4
     *
     * Item 6 is the mixed clamp: clamping the mean instead of each rating would give
     * clamp((4.4 + 5.4)/2) = 4.9 → 0.975, and the score 10.855/15.5 = 0.700323 (LEVEL_3).
     *
     * sum w     = 2.4 + 1.5 + 2.4 + 2.4 + 2.4 + 2.4                       = 13.5
     * sum w^2   = 5 * 5.76 + 2.25                                          = 31.05
     * sum w*r   = 2.4*0.85 + 1.5*0.85 + 2.4*1 + 0 + 2.4*0.75 + 2.4*0.925
     *           = 2.04 + 1.275 + 2.4 + 0 + 1.8 + 2.22                      = 9.735
     * score     = (9.735 + 2*0.5) / (13.5 + 2) = 10.735 / 15.5 = 2147/3100 = 0.692581 (6 dp)
     * sum w*raw = 2.4*0.875 + 1.5*1 + 2.4*1 + 0 + 2.4*0.75 + 2.4*1
     *           = 2.1 + 1.5 + 2.4 + 0 + 1.8 + 2.4                          = 10.2
     * raw score = (10.2 + 1) / 15.5 = 112/155                              = 0.722581 (6 dp)
     * nEff      = 13.5^2 / 31.05 = 182.25 / 31.05                          = 5.869565 (6 dp), so shown
     * Trade: one shown task, tradeScore = 0.692581, in [0.55, 0.70) = LEVEL_2; not capped.
     */
    @Test
    void aKnownModelGivesKnownScores() {
        TaskInfo task = new TaskInfo(1L, 1L, "GOLDEN", "Golden", "गोल्डन", 3, false, null);
        BiasModel model = new BiasModel(3L, BiasModel.METHOD, NOW, 20, List.of(
                new MentorLeniency(1L, new BigDecimal("0.9000"), 10, new BigDecimal("0.6000")),
                new MentorLeniency(2L, new BigDecimal("-0.6000"), 10, new BigDecimal("-0.4000"))));
        List<EvidenceInput> inputs = List.of(
                item(1, 0, approved(1, 5, 5), approved(2, 4, 3)),
                item(2, 365, approved(1, 5, 5)),
                item(3, 0, approved(2, 5, 4)),
                item(4, 0, approved(1, 1, 4)),
                item(5, 0, approved(3, 4, 4)),
                item(6, 0, approved(1, 5, 4), approved(2, 5, 4)));

        TaskScore score = VciCalculator.scoreTask(task, inputs, NOW, model);

        double[][] terms = {
                // weight, rating, rawRating
                {2.4, 0.85, 0.875},
                {1.5, 0.85, 1},
                {2.4, 1, 1},
                {2.4, 0, 0},
                {2.4, 0.75, 0.75},
                {2.4, 0.925, 1}};
        assertEquals(terms.length, score.terms().size());
        for (int i = 0; i < terms.length; i++) {
            EvidenceTerm term = score.terms().get(i);
            assertEquals(terms[i][0], term.weight(), TOLERANCE, "weight " + (i + 1));
            assertEquals(terms[i][1], term.rating(), TOLERANCE, "rating " + (i + 1));
            assertEquals(terms[i][2], term.rawRating(), TOLERANCE, "raw rating " + (i + 1));
        }
        assertEquals(2147.0 / 3100, score.score(), TOLERANCE);
        assertEquals(0.692581, score.score(), 1e-6);
        assertEquals(112.0 / 155, VciCalculator.rawScore(score), TOLERANCE);
        assertEquals(0.722581, VciCalculator.rawScore(score), 1e-6);
        assertEquals(5.869565, score.nEff(), 1e-6);
        assertEquals(6, score.countedEvidence());
        assertTrue(score.levelShown());
        TradeLevel trade = VciCalculator.tradeLevel(List.of(score));
        assertEquals(2147.0 / 3100, trade.tradeScore(), TOLERANCE);
        assertEquals(Level.LEVEL_2, trade.level());
        assertFalse(trade.safetyCapped());

        // The correction changes ratings only: which items count, and their weights, stay.
        TaskScore raw = VciCalculator.scoreTask(task, inputs, NOW);
        assertEquals(112.0 / 155, raw.score(), TOLERANCE);
        assertEquals(raw.nEff(), score.nEff());
    }

    // A worker's terms have no raw rating: rawScore must refuse them, not unbox null.
    @Test
    void rawScoreNeedsTheRawRatings() {
        TaskInfo task = new TaskInfo(1L, 1L, "T", "Task", "कार्य", 3, false, null);
        TaskScore score = VciCalculator.scoreTask(task, List.of(item(1, 0, approved(1, 5, 5))), NOW);
        TaskScore stripped = new TaskScore(score.taskId(), score.code(), score.difficulty(), score.safetyCritical(),
                score.score(), score.nEff(), score.countedEvidence(), score.levelShown(),
                score.terms().stream().map(EvidenceTerm::withoutRawRating).toList());

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> VciCalculator.rawScore(stripped));
        assertTrue(e.getMessage().contains("rawRating"), e.getMessage());
    }

    private static RaterAssessment approved(long mentor, int rating, int confidence) {
        return new RaterAssessment(mentor, Decision.APPROVED, rating, confidence, NOW);
    }

    private static EvidenceInput item(int n, double ageDays, RaterAssessment... raters) {
        return new EvidenceInput(new UUID(0, n), NOW.minusSeconds(Math.round(ageDays * 86_400)),
                new EvidenceRatings(raters.length, List.of(raters)));
    }
}
