package com.handymanhub.marketplace.service;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * A find-workers search, checked: anything out of range is an
 * IllegalArgumentException, which the API answers with 400.
 *
 * @param skillId      the trade; null for every trade
 * @param pincode      six digits, matched exactly; or null
 * @param pincodePrefix two to five digits given as the area: PIN codes that start with them
 * @param district     words given as the area: an onboarded worker's district containing them
 *                     (marketplace listings have no area field but the PIN code)
 * @param minRate      ₹ a day, inclusive; a listing with no rate is left out when either bound is set
 * @param maxRate      as minRate
 * @param minRating    1 to 5: the customer rating shown (one decimal) at least this; no reviews is left out
 * @param verifiedOnly only mentor-verified listings (MentorCheckedWork)
 * @param page         from 0; a page is {@link #PAGE_SIZE} rows
 */
public record WorkerSearchCriteria(Long skillId, String pincode, String pincodePrefix, String district,
                                   BigDecimal minRate, BigDecimal maxRate, Integer minRating,
                                   boolean verifiedOnly, Sort sort, int page) {

    public static final int PAGE_SIZE = 20;
    /** The most an admin may set (DailyRateRequestDto). */
    public static final BigDecimal MAX_RATE = new BigDecimal("20000");
    private static final int MAX_PAGE = 1000;

    private static final Pattern PINCODE = Pattern.compile("\\d{6}");
    private static final Pattern PREFIX = Pattern.compile("\\d{2,6}");
    private static final Pattern WORDS = Pattern.compile("[\\p{L}\\p{M} .'-]{2,60}");

    public enum Sort { BEST_RATED, PRICE_LOW, PRICE_HIGH, MOST_VERIFIED }

    public WorkerSearchCriteria {
        if (sort == null) sort = Sort.BEST_RATED;
        if (pincode != null && !PINCODE.matcher(pincode).matches()) {
            throw new IllegalArgumentException("pincode must be 6 digits");
        }
        if (page < 0 || page > MAX_PAGE) throw new IllegalArgumentException("page out of range");
        checkRate(minRate, "minRate");
        checkRate(maxRate, "maxRate");
        if (minRate != null && maxRate != null && minRate.compareTo(maxRate) > 0) {
            throw new IllegalArgumentException("minRate is more than maxRate");
        }
        if (minRating != null && (minRating < 1 || minRating > 5)) {
            throw new IllegalArgumentException("minRating must be 1 to 5");
        }
    }

    /** From the API's parameters: {@code area} is a PIN code's first digits or words, never with a pincode. */
    public static WorkerSearchCriteria of(Long skillId, String pincode, String area, BigDecimal minRate,
                                          BigDecimal maxRate, Integer minRating, Boolean verifiedOnly,
                                          Sort sort, Integer page) {
        String where = blankToNull(area);
        String prefix = null;
        String district = null;
        if (where != null) {
            if (blankToNull(pincode) != null) {
                throw new IllegalArgumentException("Give a pincode or an area, not both");
            }
            String compact = where.replace(" ", "");
            if (PREFIX.matcher(compact).matches()) {
                if (compact.length() == 6) pincode = compact;
                else prefix = compact;
            } else if (WORDS.matcher(where).matches() && where.codePoints().anyMatch(Character::isLetter)) {
                district = where.replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
            } else {
                throw new IllegalArgumentException("area must be a PIN code's first digits or a place name");
            }
        }
        return new WorkerSearchCriteria(skillId, blankToNull(pincode), prefix, district, minRate, maxRate,
                minRating, Boolean.TRUE.equals(verifiedOnly), sort, page == null ? 0 : page);
    }

    private static void checkRate(BigDecimal rate, String name) {
        if (rate != null && (rate.signum() < 0 || rate.compareTo(MAX_RATE) > 0)) {
            throw new IllegalArgumentException(name + " must be 0 to " + MAX_RATE);
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
