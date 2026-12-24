package com.handymanhub.scoring;

import com.handymanhub.assessment.Decision;
import com.handymanhub.assessment.EvidenceRatings;
import com.handymanhub.assessment.RaterAssessment;
import com.handymanhub.catalogue.TaskInfo;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class VciCalculatorTest {

    private static final Instant NOW = Instant.parse("2026-12-24T00:00:00Z");
    private static final double EPS = 1e-9;

    @Test
    void oneFreshConfidentFiveOnDifficultyThreeScores080() {
        TaskScore score = score(task(3, false), item(0, approved(5, 5)));

        assertEquals(0.80, score.score(), EPS);
        assertEquals(1.0, score.nEff(), EPS);
        assertEquals(1, score.countedEvidence());
        EvidenceTerm term = score.terms().get(0);
        assertEquals(0.0, term.ageDays(), EPS);
        assertEquals(1.0, term.recency(), EPS);
        assertEquals(1.0, term.confidence(), EPS);
        assertEquals(3.0, term.weight(), EPS);
        assertEquals(1.0, term.rating(), EPS);
    }

    @Test
    void ageIsFractionalDaysAndHalvesTheWeightAfterAYear() {
        TaskScore score = score(task(3, false), item(1.5, approved(5, 5)), item(365, approved(5, 5)));

        assertEquals(1.5, score.terms().get(0).ageDays(), EPS);
        assertEquals(Math.pow(0.5, 1.5 / 365), score.terms().get(0).recency(), EPS);
        assertEquals(0.5, score.terms().get(1).recency(), EPS);
        assertEquals(1.5, score.terms().get(1).weight(), EPS);
    }

    @Test
    void noEvidenceScoresTheHalfPriorWithNEffZero() {
        TaskScore score = score(task(3, false));

        assertEquals(0.5, score.score(), EPS);
        assertEquals(0.0, score.nEff(), EPS);
        assertEquals(0, score.countedEvidence());
        assertFalse(score.levelShown());
        assertEquals(List.of(), score.terms());
    }

    @Test
    void rejectedEvidenceIsExcludedNotScoredZero() {
        TaskScore score = score(task(3, false),
                item(0, approved(5, 5), new Rating(Decision.REJECTED, null, 5)));

        assertEquals(0.5, score.score(), EPS);
        assertEquals(0, score.countedEvidence());
        assertEquals(List.of(), score.terms());
    }

    @Test
    void needsMoreIsExcluded() {
        TaskScore score = score(task(3, false),
                item(0, approved(5, 5), new Rating(Decision.NEEDS_MORE, null, 5)));

        assertEquals(0.5, score.score(), EPS);
        assertEquals(0, score.countedEvidence());
    }

    @Test
    void anItemNobodyApprovedIsExcluded() {
        assertEquals(0, score(task(3, false), item(30)).countedEvidence());
    }

    @Test
    void waitsForEveryRaterUntilSevenDaysPass() {
        EvidenceRatings oneOfTwo = ratings(2, approved(5, 5));
        EvidenceInput day6 = new EvidenceInput(UUID.randomUUID(), NOW.minus(Duration.ofDays(6)), oneOfTwo);
        EvidenceInput day7 = new EvidenceInput(UUID.randomUUID(), NOW.minus(Duration.ofDays(7)), oneOfTwo);

        assertEquals(0, VciCalculator.scoreTask(task(3, false), List.of(day6), NOW).countedEvidence());
        assertEquals(1, VciCalculator.scoreTask(task(3, false), List.of(day7), NOW).countedEvidence());
    }

    @Test
    void severalRatersAreAveraged() {
        EvidenceTerm term = score(task(3, false), item(0, approved(5, 5), approved(4, 3))).terms().get(0);

        assertEquals(0.875, term.rating(), EPS);
        assertEquals(0.8, term.confidence(), EPS);
        assertEquals(2.4, term.weight(), EPS);
    }

    @Test
    void oldGoodEvidenceNeverLowersTheScore() {
        double before = score(task(3, false), item(0, approved(5, 5))).score();
        double after = score(task(3, false), item(0, approved(5, 5)), item(730, approved(5, 5))).score();

        assertTrue(after >= before, after + " < " + before);
    }

    @Test
    void lowConfidenceNeverLowersTheScore() {
        double before = score(task(3, false), item(0, approved(5, 5))).score();
        double after = score(task(3, false), item(0, approved(5, 5)), item(0, approved(5, 3))).score();

        assertTrue(after >= before, after + " < " + before);
    }

    @Test
    void threeEqualItemsHaveNEffThree() {
        TaskScore score = score(task(3, false),
                item(0, approved(4, 4)), item(0, approved(4, 4)), item(0, approved(4, 4)));

        assertEquals(3.0, score.nEff(), EPS);
        assertTrue(score.levelShown());
    }

    @Test
    void levelHiddenBelowNEffThree() {
        TaskScore score = score(task(3, false), item(0, approved(5, 5)), item(0, approved(5, 5)));

        assertFalse(score.levelShown());
        TradeLevel level = VciCalculator.tradeLevel(List.of(score));
        assertEquals(Level.NOT_ENOUGH_EVIDENCE, level.level());
        assertNull(level.tradeScore());
        assertFalse(level.safetyCapped());
    }

    @Test
    void failedSafetyCriticalTaskCapsTheTrade() {
        TaskScore good = shown(3, false, 0.95);
        TaskScore failed = score(task(2, true), item(0, approved(2, 5)));
        assertEquals(0.375, failed.score(), EPS);

        TradeLevel level = VciCalculator.tradeLevel(List.of(good, failed));
        assertEquals(Level.SUPERVISED_ONLY, level.level());
        assertTrue(level.safetyCapped());
        assertEquals(0.95, level.tradeScore(), EPS);

        // The cap applies even when no task has enough evidence for a score.
        level = VciCalculator.tradeLevel(List.of(failed));
        assertEquals(Level.SUPERVISED_ONLY, level.level());
        assertTrue(level.safetyCapped());
        assertNull(level.tradeScore());
    }

    @Test
    void onlyAFailedSafetyCriticalTaskWithEvidenceCaps() {
        // Exactly 0.5 is not failed; no counted evidence is not failed; a failed ordinary task is not capped.
        TaskScore atHalf = score(task(2, true), item(0, approved(2, 5)), item(0, approved(4, 5)));
        TaskScore untried = score(task(2, true));
        TaskScore ordinary = score(task(2, false), item(0, approved(1, 5)));

        TradeLevel level = VciCalculator.tradeLevel(List.of(shown(3, false, 0.95), atHalf, untried, ordinary));

        assertFalse(level.safetyCapped());
        assertEquals(Level.LEVEL_4, level.level());
    }

    @Test
    void tradeScoreIsDifficultyWeighted() {
        TaskScore hidden = score(task(5, false), item(0, approved(1, 5)));

        TradeLevel level = VciCalculator.tradeLevel(List.of(shown(1, false, 0.6), shown(3, false, 0.8), hidden));

        assertEquals(0.75, level.tradeScore(), EPS);
        assertEquals(Level.LEVEL_3, level.level());
    }

    @Test
    void bandsStartAtTheirLowerBounds() {
        assertEquals(Level.SUPERVISED_ONLY, levelAt(0.549999));
        assertEquals(Level.LEVEL_2, levelAt(0.55));
        assertEquals(Level.LEVEL_2, levelAt(0.699999));
        assertEquals(Level.LEVEL_3, levelAt(0.70));
        assertEquals(Level.LEVEL_3, levelAt(0.849999));
        assertEquals(Level.LEVEL_4, levelAt(0.85));
        // A weighted mean that is 0.7 on paper but 0.6999999999999998 in doubles.
        assertEquals(Level.LEVEL_3, VciCalculator.tradeLevel(
                List.of(shown(1, false, 0.7), shown(1, false, 0.7), shown(1, false, 0.7))).level());
    }

    private static Level levelAt(double score) {
        return VciCalculator.tradeLevel(List.of(shown(1, false, score))).level();
    }

    private record Rating(Decision decision, Integer rating, int confidence) {}

    private static Rating approved(int rating, int confidence) {
        return new Rating(Decision.APPROVED, rating, confidence);
    }

    private static EvidenceRatings ratings(int assigned, Rating... ratings) {
        List<RaterAssessment> list = new ArrayList<>();
        Arrays.stream(ratings).forEach(r -> list.add(
                new RaterAssessment((long) list.size() + 1, r.decision(), r.rating(), r.confidence(), NOW)));
        return new EvidenceRatings(assigned, list);
    }

    /** Settled: every assigned rater has answered, or (with none given) by age alone. */
    private static EvidenceInput item(double ageDays, Rating... ratings) {
        Instant submittedAt = NOW.minusSeconds(Math.round(ageDays * 86_400));
        return new EvidenceInput(UUID.randomUUID(), submittedAt, ratings(ratings.length, ratings));
    }

    private static TaskInfo task(int difficulty, boolean safetyCritical) {
        return new TaskInfo(1L, 1L, "T", "Task", "कार्य", difficulty, safetyCritical, null);
    }

    private static TaskScore score(TaskInfo task, EvidenceInput... inputs) {
        return VciCalculator.scoreTask(task, List.of(inputs), NOW);
    }

    private static TaskScore shown(int difficulty, boolean safetyCritical, double score) {
        return new TaskScore(1L, "T", difficulty, safetyCritical, score, 4.0, 4, true, List.of());
    }
}
