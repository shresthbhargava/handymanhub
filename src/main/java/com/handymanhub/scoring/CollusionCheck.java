package com.handymanhub.scoring;

import com.handymanhub.assessment.EvidenceRatings;

import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * The collusion check (spec 4.6). Report only: it flags, and nothing acts on
 * the flag. Pure.
 * <p>
 * A mentor–worker pair is flagged when, across {@value #MIN_ITEMS} or more of
 * the worker's co-rated items that the mentor rated, the mentor's deviation
 * ({@link CoRating}) is more than {@value #THRESHOLD} on average. The ratings
 * are raw, not bias-corrected: the correction would hide the very excess the
 * check looks for.
 * <p>
 * The mean is exact; it is compared with an epsilon, as {@link VciCalculator}
 * compares, and reported rounded once to 4 places HALF_UP.
 */
public final class CollusionCheck {

    static final int MIN_ITEMS = 5;
    static final double THRESHOLD = 1.0;
    private static final double EPSILON = 1e-9;
    private static final int SCALE = 4;
    private static final RoundingMode ROUNDING = RoundingMode.HALF_UP;

    private CollusionCheck() {}

    /**
     * The flagged pairs, by mean excess descending, then mentor and worker
     * ascending. Items with no entry in {@code workerOf} are left out.
     */
    public static List<CollusionFlag> flag(Map<UUID, EvidenceRatings> ratings, Map<UUID, Long> workerOf) {
        Map<Pair, CoRating.Sum> byPair = new TreeMap<>(Pair.ORDER);
        ratings.forEach((evidenceId, item) -> {
            Long workerProfileId = workerOf.get(evidenceId);
            if (workerProfileId == null) {
                return;
            }
            for (CoRating.Deviation d : CoRating.deviations(item)) {
                byPair.computeIfAbsent(new Pair(d.mentorProfileId(), workerProfileId), p -> new CoRating.Sum())
                        .add(d);
            }
        });
        List<Flagged> flagged = new ArrayList<>();
        byPair.forEach((pair, sum) -> {
            int n = sum.items();
            if (n < MIN_ITEMS) {
                return;
            }
            double mean = sum.dividedBy(n, MathContext.DECIMAL64).doubleValue();
            if (mean > THRESHOLD + EPSILON) {
                flagged.add(new Flagged(mean, new CollusionFlag(pair.mentorProfileId(), pair.workerProfileId(), n,
                        sum.dividedBy(n, SCALE, ROUNDING))));
            }
        });
        // byPair is in mentor, worker order, and the sort is stable.
        return flagged.stream()
                .sorted(Comparator.comparingDouble(Flagged::mean).reversed())
                .map(Flagged::flag)
                .toList();
    }

    private record Pair(Long mentorProfileId, Long workerProfileId) {
        static final Comparator<Pair> ORDER =
                Comparator.comparing(Pair::mentorProfileId).thenComparing(Pair::workerProfileId);
    }

    private record Flagged(double mean, CollusionFlag flag) {}
}
