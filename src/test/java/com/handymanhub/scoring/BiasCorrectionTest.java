package com.handymanhub.scoring;

import com.handymanhub.assessment.Decision;
import com.handymanhub.assessment.EvidenceRatings;
import com.handymanhub.assessment.RaterAssessment;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

// Spec 4.6. Stored values are exact fractions rounded once, HALF_UP to 4 places.
class BiasCorrectionTest {

    private static final Instant AT = Instant.parse("2026-12-24T00:00:00Z");

    /*
     * item 1: m1 = 5, m2 = 4, m3 = 2
     *   m1: 5 - (4+2)/2 = 2      m2: 4 - (5+2)/2 = 0.5      m3: 2 - (5+4)/2 = -2.5
     * item 2: m1 = 4, m2 = 2
     *   m1: 4 - 2 = 2            m2: 2 - 4 = -2
     *
     * m1: n = 2, leniency = (2 + 2)/2 = 2,          shrunk = 2 * 2/7     = 0.571428… → 0.5714
     * m2: n = 2, leniency = (0.5 - 2)/2 = -0.75,    shrunk = -0.75 * 2/7 = -0.214285… → -0.2143
     * m3: n = 1, leniency = -2.5,                   shrunk = -2.5 * 1/6  = -0.416666… → -0.4167
     */
    @Test
    void shrinkageMatchesTheSpec() {
        BiasModel model = BiasCorrection.compute(List.of(
                item(approved(1, 5), approved(2, 4), approved(3, 2)),
                item(approved(1, 4), approved(2, 2))));

        assertEquals(BiasModel.METHOD, model.version());
        assertEquals("dev-shrink-1", model.version());
        assertNull(model.runId());
        assertEquals(2, model.itemsUsed());
        assertEquals(List.of(
                new MentorLeniency(1L, new BigDecimal("2.0000"), 2, new BigDecimal("0.5714")),
                new MentorLeniency(2L, new BigDecimal("-0.7500"), 2, new BigDecimal("-0.2143")),
                new MentorLeniency(3L, new BigDecimal("-2.5000"), 1, new BigDecimal("-0.4167"))),
                model.mentors());
        assertEquals(new BigDecimal("0.5714"), model.shrunk(1L));
        assertEquals(new BigDecimal("-0.4167"), model.shrunk(3L));
    }

    @Test
    void theInputOrderDoesNotMatter() {
        List<EvidenceRatings> items = new ArrayList<>(List.of(
                item(approved(1, 5), approved(2, 4), approved(3, 2)),
                item(approved(2, 2), approved(1, 4)),
                item(approved(3, 1), approved(1, 3))));
        BiasModel first = BiasCorrection.compute(items);
        Collections.reverse(items);

        assertEquals(first, BiasCorrection.compute(items));
    }

    @Test
    void aMentorWithTwoCoRatedItemsBarelyMoves() {
        // m1 always rates 2 above m2: leniency +2 whatever the sample size.
        BiasModel two = BiasCorrection.compute(pairs(2));
        BiasModel forty = BiasCorrection.compute(pairs(40));

        assertEquals(new BigDecimal("2.0000"), two.mentors().get(0).leniency());
        assertEquals(new BigDecimal("0.5714"), two.shrunk(1L));     // 2 * 2/7: under a third of the way
        assertEquals(new BigDecimal("2.0000"), forty.mentors().get(0).leniency());
        assertEquals(40, forty.mentors().get(0).coRatedItems());
        assertEquals(new BigDecimal("1.7778"), forty.shrunk(1L));   // 2 * 40/45: almost all of it
        assertEquals(new BigDecimal("-1.7778"), forty.shrunk(2L));
    }

    @Test
    void correctionIsClampedTo1And5() {
        BiasModel model = model(new MentorLeniency(1L, new BigDecimal("-3.0000"), 9, new BigDecimal("-2.0000")),
                new MentorLeniency(2L, new BigDecimal("3.0000"), 9, new BigDecimal("2.0000")),
                new MentorLeniency(3L, new BigDecimal("0.5000"), 5, new BigDecimal("0.2500")));

        assertEquals(new BigDecimal("5"), strip(model.corrected(1L, 4)));   // 6 → 5
        assertEquals(new BigDecimal("5"), strip(model.corrected(1L, 3)));   // exactly 5
        assertEquals(new BigDecimal("4"), strip(model.corrected(1L, 2)));
        assertEquals(new BigDecimal("1"), strip(model.corrected(2L, 2)));   // 0 → 1
        assertEquals(new BigDecimal("1"), strip(model.corrected(2L, 3)));   // exactly 1
        assertEquals(new BigDecimal("4.75"), strip(model.corrected(3L, 5)));
        assertEquals(new BigDecimal("4"), strip(model.corrected(99L, 4)), "a mentor not in the model");
        assertEquals(new BigDecimal("4"), strip(BiasModel.EMPTY.corrected(1L, 4)));
    }

    @Test
    void itemsWithFewerThanTwoRatingsDoNotCount() {
        BiasModel model = BiasCorrection.compute(List.of(
                item(approved(1, 5)),
                // Only APPROVED carries a rating: one approval and one NEEDS_MORE is not co-rated.
                item(approved(1, 5), new RaterAssessment(2L, Decision.NEEDS_MORE, null, 3, AT)),
                item(approved(2, 1), new RaterAssessment(3L, Decision.REJECTED, null, 4, AT)),
                item()));

        assertEquals(0, model.itemsUsed());
        assertEquals(List.of(), model.mentors());
        assertEquals(BigDecimal.ZERO, model.shrunk(1L));
        assertEquals(BiasModel.METHOD, model.version());

        // A third rater's NEEDS_MORE leaves the other two co-rated, and only they get a leniency.
        BiasModel two = BiasCorrection.compute(List.of(
                item(approved(1, 5), approved(2, 3), new RaterAssessment(3L, Decision.NEEDS_MORE, null, 3, AT))));
        assertEquals(1, two.itemsUsed());
        assertEquals(List.of(1L, 2L), two.mentors().stream().map(MentorLeniency::mentorProfileId).toList());
        assertEquals(new BigDecimal("2.0000"), two.mentors().get(0).leniency());
    }

    @Test
    void anEmptyInputGivesAModelWithNoMentors() {
        BiasModel model = BiasCorrection.compute(List.of());

        assertEquals(0, model.itemsUsed());
        assertEquals(List.of(), model.mentors());
        assertEquals(BiasModel.METHOD, model.version());
    }

    @Test
    void emptyIsNoRunAndLabelledNone() {
        assertNull(BiasModel.EMPTY.runId());
        assertNull(BiasModel.EMPTY.computedAt());
        assertEquals("none", BiasModel.EMPTY.version());
        assertEquals("none", BiasModel.EMPTY.label());
        assertEquals("dev-shrink-1 run 12",
                new BiasModel(12L, BiasModel.METHOD, AT, 0, List.of()).label());
    }

    private static List<EvidenceRatings> pairs(int n) {
        List<EvidenceRatings> items = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            items.add(item(approved(1, 5), approved(2, 3)));
        }
        return items;
    }

    private static BiasModel model(MentorLeniency... mentors) {
        return new BiasModel(1L, BiasModel.METHOD, AT, 9, List.of(mentors));
    }

    private static BigDecimal strip(BigDecimal value) {
        return value.stripTrailingZeros();
    }

    private static RaterAssessment approved(long mentor, int rating) {
        return new RaterAssessment(mentor, Decision.APPROVED, rating, 5, AT);
    }

    private static EvidenceRatings item(RaterAssessment... raters) {
        return new EvidenceRatings(raters.length, List.of(raters));
    }
}
