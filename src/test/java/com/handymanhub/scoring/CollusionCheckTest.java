package com.handymanhub.scoring;

import com.handymanhub.assessment.Decision;
import com.handymanhub.assessment.EvidenceRatings;
import com.handymanhub.assessment.RaterAssessment;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/*
 * Spec 4.6, report only: a mentor–worker pair is flagged when, across 5 or more
 * co-rated items of that worker, the mentor's rating exceeds the mean of the
 * other raters' ratings by more than 1.0 on average. Raw ratings.
 */
class CollusionCheckTest {

    private static final Instant AT = Instant.parse("2026-12-29T00:00:00Z");
    private static final long LENIENT = 1L;
    private static final long OTHER = 2L;
    private static final long WORKER = 100L;

    @Test
    void fourItemsAreNeverFlagged() {
        Input in = new Input();
        for (int i = 0; i < 4; i++) {
            in.add(WORKER, approved(LENIENT, 5), approved(OTHER, 1)); // excess 4
        }

        assertEquals(List.of(), in.flags());
    }

    @Test
    void fiveItemsWithAMeanExcessOfExactlyOneAreNotFlagged() {
        Input in = new Input();
        for (int i = 0; i < 5; i++) {
            in.add(WORKER, approved(LENIENT, 4), approved(OTHER, 3)); // excess 1
        }

        assertEquals(List.of(), in.flags());
    }

    /*
     * Excesses in thirds that add up to exactly 5 over 5 items, so the mean is exactly 1:
     *   5 vs 4,4,3: 5 - 11/3 = 4/3 (twice)    4 vs 4,4,3: 4 - 11/3 = 1/3    4 vs 3: 1 (twice)
     */
    @Test
    void anExactMeanOfOneFromThirdsIsNotFlagged() {
        Input in = new Input();
        in.add(WORKER, approved(LENIENT, 5), approved(OTHER, 4), approved(3L, 4), approved(4L, 3));
        in.add(WORKER, approved(LENIENT, 5), approved(OTHER, 4), approved(3L, 4), approved(4L, 3));
        in.add(WORKER, approved(LENIENT, 4), approved(OTHER, 4), approved(3L, 4), approved(4L, 3));
        in.add(WORKER, approved(LENIENT, 4), approved(OTHER, 3));
        in.add(WORKER, approved(LENIENT, 4), approved(OTHER, 3));

        assertEquals(List.of(), in.flags());
    }

    /* 4 items of excess 1 and one of 5 vs 4,4,3 (4/3): mean (4 + 4/3)/5 = 16/15 = 1.0666… → 1.0667 */
    @Test
    void fiveItemsJustOverOneAreFlagged() {
        Input in = new Input();
        for (int i = 0; i < 4; i++) {
            in.add(WORKER, approved(LENIENT, 4), approved(OTHER, 3));
        }
        in.add(WORKER, approved(LENIENT, 5), approved(OTHER, 4), approved(3L, 4), approved(4L, 3));

        assertEquals(List.of(new CollusionFlag(LENIENT, WORKER, 5, new BigDecimal("1.0667"))), in.flags());
    }

    // Each mentor's excess counts across that worker's items only.
    @Test
    void itemsOfDifferentWorkersAreNotPooled() {
        Input in = new Input();
        for (int i = 0; i < 3; i++) {
            in.add(WORKER, approved(LENIENT, 5), approved(OTHER, 2));
            in.add(WORKER + 1, approved(LENIENT, 5), approved(OTHER, 2));
        }

        assertEquals(List.of(), in.flags());
    }

    // Only APPROVED assessments carry a rating; an item with one rating is not co-rated.
    @Test
    void itemsWithFewerThanTwoRatingsDoNotCount() {
        Input in = new Input();
        for (int i = 0; i < 4; i++) {
            in.add(WORKER, approved(LENIENT, 5), approved(OTHER, 2));
        }
        in.add(WORKER, approved(LENIENT, 5), rejected(OTHER));
        in.add(WORKER, approved(LENIENT, 5));

        assertEquals(List.of(), in.flags());
    }

    // An item without a submitted worker, such as a withdrawn worker's, is left out.
    @Test
    void itemsWithNoKnownWorkerAreLeftOut() {
        Input in = new Input();
        for (int i = 0; i < 5; i++) {
            in.add(WORKER, approved(LENIENT, 5), approved(OTHER, 2));
        }
        in.workerOf.remove(in.workerOf.keySet().iterator().next());

        assertEquals(List.of(), in.flags());
    }

    // The flag is per pair: the other rater, rating low, is not flagged with it.
    @Test
    void onlyTheMentorWhoseRatingsExceedTheOthersIsFlagged() {
        Input in = new Input();
        for (int i = 0; i < 5; i++) {
            in.add(WORKER, approved(LENIENT, 5), approved(OTHER, 2));
        }

        assertEquals(List.of(new CollusionFlag(LENIENT, WORKER, 5, new BigDecimal("3.0000"))), in.flags());
    }

    // Ties keep a fixed order, so the report reads the same each time.
    @Test
    void sortedByExcessDescendingThenMentorThenWorker() {
        Input in = new Input();
        for (int i = 0; i < 5; i++) {
            in.add(200L, approved(5L, 5), approved(OTHER, 3));  // 5 → 200: 2
            in.add(300L, approved(6L, 5), approved(OTHER, 2));  // 6 → 300: 3
            in.add(400L, approved(5L, 4), approved(OTHER, 2));  // 5 → 400: 2
            in.add(100L, approved(7L, 4), approved(OTHER, 2));  // 7 → 100: 2
        }
        List<CollusionFlag> expected = List.of(
                new CollusionFlag(6L, 300L, 5, new BigDecimal("3.0000")),
                new CollusionFlag(5L, 200L, 5, new BigDecimal("2.0000")),
                new CollusionFlag(5L, 400L, 5, new BigDecimal("2.0000")),
                new CollusionFlag(7L, 100L, 5, new BigDecimal("2.0000")));

        assertEquals(expected, in.flags());
        assertEquals(expected, in.reversed().flags(), "the input order does not matter");
    }

    // 2/3 is rounded once, from the exact mean, HALF_UP to 4 places.
    @Test
    void theMeanExcessIsExactThenRoundedToFourPlaces() {
        Input in = new Input();
        // 5 vs 3,3,2: 5 - 8/3 = 7/3 (three times), 4 vs 3: 1 (three times): mean (7 + 3)/6 = 5/3 → 1.6667
        for (int i = 0; i < 3; i++) {
            in.add(WORKER, approved(LENIENT, 5), approved(OTHER, 3), approved(3L, 3), approved(4L, 2));
            in.add(WORKER, approved(LENIENT, 4), approved(OTHER, 3));
        }

        assertEquals(new CollusionFlag(LENIENT, WORKER, 6, new BigDecimal("1.6667")), in.flags().get(0));
    }

    /** Ratings by item, and each item's worker, in insertion order. */
    private static final class Input {
        final Map<UUID, EvidenceRatings> ratings = new LinkedHashMap<>();
        final Map<UUID, Long> workerOf = new LinkedHashMap<>();

        void add(long workerProfileId, RaterAssessment... raters) {
            UUID id = UUID.randomUUID();
            ratings.put(id, new EvidenceRatings(raters.length, List.of(raters)));
            workerOf.put(id, workerProfileId);
        }

        Input reversed() {
            Input copy = new Input();
            List<UUID> ids = new ArrayList<>(ratings.keySet());
            Collections.reverse(ids);
            for (UUID id : ids) {
                copy.ratings.put(id, ratings.get(id));
                copy.workerOf.put(id, workerOf.get(id));
            }
            return copy;
        }

        List<CollusionFlag> flags() {
            return CollusionCheck.flag(ratings, workerOf);
        }
    }

    private static RaterAssessment approved(long mentorProfileId, int rating) {
        return new RaterAssessment(mentorProfileId, Decision.APPROVED, rating, 5, AT);
    }

    private static RaterAssessment rejected(long mentorProfileId) {
        return new RaterAssessment(mentorProfileId, Decision.REJECTED, null, 5, AT);
    }
}
