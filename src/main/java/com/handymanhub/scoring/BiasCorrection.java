package com.handymanhub.scoring;

import com.handymanhub.assessment.EvidenceRatings;
import com.handymanhub.assessment.RaterAssessment;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Computes a bias model (spec 4.6, {@value BiasModel#METHOD}). Pure.
 * <p>
 * A co-rated item has two or more ratings; only APPROVED assessments carry one.
 * For each mentor m, leniency_m is the mean, over m's co-rated items, of m's
 * rating minus the mean of the other raters' ratings; n_m is the number of those
 * items; shrunk_m = leniency_m × n_m / (n_m + 5).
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
        Map<Long, Deviation> byMentor = new TreeMap<>();
        int itemsUsed = 0;
        for (EvidenceRatings item : items) {
            List<RaterAssessment> rated = item.latestPerRater().stream()
                    .filter(r -> r.rating() != null)
                    .toList();
            int k = rated.size();
            if (k < 2) {
                continue;
            }
            itemsUsed++;
            long sum = rated.stream().mapToLong(RaterAssessment::rating).sum();
            for (RaterAssessment r : rated) {
                // r − (sum − r) / (k − 1) = (k·r − sum) / (k − 1)
                byMentor.computeIfAbsent(r.mentorProfileId(), id -> new Deviation())
                        .add(k * (long) r.rating() - sum, k - 1);
            }
        }
        List<MentorLeniency> mentors = byMentor.entrySet().stream()
                .map(e -> e.getValue().toLeniency(e.getKey()))
                .toList();
        return new BiasModel(null, BiasModel.METHOD, null, itemsUsed, mentors);
    }

    /** The sum of one mentor's deviations, as an exact fraction, and how many there are. */
    private static final class Deviation {
        private BigInteger numerator = BigInteger.ZERO;
        private BigInteger denominator = BigInteger.ONE;
        private int items;

        void add(long num, long den) {
            BigInteger n = BigInteger.valueOf(num);
            BigInteger d = BigInteger.valueOf(den);
            numerator = numerator.multiply(d).add(n.multiply(denominator));
            denominator = denominator.multiply(d);
            BigInteger gcd = numerator.gcd(denominator);
            if (!gcd.equals(BigInteger.ZERO) && !gcd.equals(BigInteger.ONE)) {
                numerator = numerator.divide(gcd);
                denominator = denominator.divide(gcd);
            }
            items++;
        }

        MentorLeniency toLeniency(Long mentorProfileId) {
            Objects.requireNonNull(mentorProfileId);
            BigInteger n = BigInteger.valueOf(items);
            // leniency = sum / n;  shrunk = leniency × n / (n + 5) = sum / (n + 5)
            BigDecimal leniency = divide(numerator, denominator.multiply(n));
            BigDecimal shrunk = divide(numerator, denominator.multiply(n.add(BigInteger.valueOf(PRIOR_ITEMS))));
            return new MentorLeniency(mentorProfileId, leniency, items, shrunk);
        }

        private static BigDecimal divide(BigInteger num, BigInteger den) {
            return new BigDecimal(num).divide(new BigDecimal(den), SCALE, ROUNDING);
        }
    }
}
