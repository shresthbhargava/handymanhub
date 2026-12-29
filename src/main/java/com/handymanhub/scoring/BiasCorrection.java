package com.handymanhub.scoring;

import com.handymanhub.assessment.EvidenceRatings;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Computes a bias model (spec 4.6, {@value BiasModel#METHOD}). Pure.
 * <p>
 * For each mentor m, leniency_m is the mean of m's deviations on co-rated items
 * ({@link CoRating}); n_m is the number of those items;
 * shrunk_m = leniency_m × n_m / (n_m + 5).
 * <p>
 * The arithmetic is in exact fractions. Leniency and shrunk are each rounded
 * once, from their exact values, to 4 places HALF_UP (halves away from zero):
 * what DECIMAL(6,4) stores. So the result does not depend on the input order.
 */
public final class BiasCorrection {

    static final int SCALE = 4;
    static final RoundingMode ROUNDING = RoundingMode.HALF_UP;
    private static final int PRIOR_ITEMS = 5;

    private BiasCorrection() {}

    public static BiasModel compute(Collection<EvidenceRatings> items) {
        Map<Long, CoRating.Sum> byMentor = new TreeMap<>();
        int itemsUsed = 0;
        for (EvidenceRatings item : items) {
            List<CoRating.Deviation> deviations = CoRating.deviations(item);
            if (deviations.isEmpty()) {
                continue;
            }
            itemsUsed++;
            for (CoRating.Deviation d : deviations) {
                byMentor.computeIfAbsent(d.mentorProfileId(), id -> new CoRating.Sum()).add(d);
            }
        }
        List<MentorLeniency> mentors = byMentor.entrySet().stream()
                .map(e -> toLeniency(e.getKey(), e.getValue()))
                .toList();
        return new BiasModel(null, BiasModel.METHOD, null, itemsUsed, mentors);
    }

    private static MentorLeniency toLeniency(Long mentorProfileId, CoRating.Sum sum) {
        Objects.requireNonNull(mentorProfileId);
        int n = sum.items();
        // leniency = sum / n;  shrunk = leniency × n / (n + 5) = sum / (n + 5)
        BigDecimal leniency = sum.dividedBy(n, SCALE, ROUNDING);
        BigDecimal shrunk = sum.dividedBy(n + PRIOR_ITEMS, SCALE, ROUNDING);
        return new MentorLeniency(mentorProfileId, leniency, n, shrunk);
    }
}
