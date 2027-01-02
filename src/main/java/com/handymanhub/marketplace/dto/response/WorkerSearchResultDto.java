package com.handymanhub.marketplace.dto.response;

import java.math.BigDecimal;

/**
 * One card of the find-workers search: a listing with one of its trades. No
 * phone, email or district: the customer reaches the worker through a booking.
 *
 * <p>Two separate signals, never merged: averageRating and totalReviews are
 * what customers said (averageRating null with no reviews); mentorVerified and
 * mentorCheckedJobs are what mentors checked (see MentorCheckedWork for the
 * exact rule; mentorCheckedJobs null unless verified).
 */
public record WorkerSearchResultDto(
        Long workerId,
        String workerName,
        Long skillId,
        String skillName,
        String skillCategory,
        String pincode,
        Integer experienceYears,
        // ₹ a day, set by an admin; null when not set.
        BigDecimal dailyRate,
        Double averageRating,
        long totalReviews,
        boolean mentorVerified,
        Integer mentorCheckedJobs) {}
