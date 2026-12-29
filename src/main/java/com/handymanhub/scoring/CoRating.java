package com.handymanhub.scoring;

import com.handymanhub.assessment.EvidenceRatings;
import com.handymanhub.assessment.RaterAssessment;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.List;

/**
 * Co-rated items (spec 4.6), shared by the bias correction and the collusion
 * check. Pure.
 * <p>
 * An item is co-rated when it has two or more ratings; only APPROVED
 * assessments carry one. On a co-rated item, a rater's deviation is their
 * rating minus the mean of the other raters' ratings, kept as an exact fraction.
 */
final class CoRating {

    private CoRating() {}

    /** One rater's deviation on one co-rated item: numerator / denominator, exactly. */
    record Deviation(Long mentorProfileId, long numerator, long denominator) {}

    /** Each rater's deviation on the item, in the order of its ratings; none if it is not co-rated. */
    static List<Deviation> deviations(EvidenceRatings item) {
        List<RaterAssessment> rated = item.latestPerRater().stream()
                .filter(r -> r.rating() != null)
                .toList();
        int k = rated.size();
        if (k < 2) {
            return List.of();
        }
        long sum = rated.stream().mapToLong(RaterAssessment::rating).sum();
        // r − (sum − r) / (k − 1) = (k·r − sum) / (k − 1)
        return rated.stream()
                .map(r -> new Deviation(r.mentorProfileId(), k * (long) r.rating() - sum, k - 1))
                .toList();
    }

    /** A running sum of deviations, as an exact fraction, and how many there are. */
    static final class Sum {
        private BigInteger numerator = BigInteger.ZERO;
        private BigInteger denominator = BigInteger.ONE;
        private int items;

        void add(Deviation deviation) {
            BigInteger n = BigInteger.valueOf(deviation.numerator());
            BigInteger d = BigInteger.valueOf(deviation.denominator());
            numerator = numerator.multiply(d).add(n.multiply(denominator));
            denominator = denominator.multiply(d);
            BigInteger gcd = numerator.gcd(denominator);
            if (!gcd.equals(BigInteger.ZERO) && !gcd.equals(BigInteger.ONE)) {
                numerator = numerator.divide(gcd);
                denominator = denominator.divide(gcd);
            }
            items++;
        }

        int items() {
            return items;
        }

        /** The sum divided by {@code by}, rounded once from the exact value. */
        BigDecimal dividedBy(long by, int scale, RoundingMode rounding) {
            return new BigDecimal(numerator)
                    .divide(new BigDecimal(denominator.multiply(BigInteger.valueOf(by))), scale, rounding);
        }

        /** The sum divided by {@code by}, to the precision of {@code context}. */
        BigDecimal dividedBy(long by, MathContext context) {
            return new BigDecimal(numerator)
                    .divide(new BigDecimal(denominator.multiply(BigInteger.valueOf(by))), context);
        }
    }
}
